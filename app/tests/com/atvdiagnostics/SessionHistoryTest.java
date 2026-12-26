package com.atvdiagnostics;

import android.content.Intent;
import android.net.Uri;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicLong;
import java.util.zip.ZipFile;

public final class SessionHistoryTest {
    private static final long START = 1600000000000L;
    private static void eq(Object expected, Object actual) {
        if (!Objects.equals(expected, actual)) throw new AssertionError(expected + " != " + actual);
    }
    private static File fixture(Path directory, String name, String... lines) throws IOException {
        Path file = directory.resolve(name);
        Files.writeString(file, String.join("\n", lines) + "\n");
        return file.toFile();
    }
    private static String event(String type, long wall, Long elapsed, JSONObject data) {
        return SessionLog.json("type", type, "utc", SessionLog.utc(wall), "elapsed_ms", elapsed, "data", data).toString();
    }
    private static SessionHistory.Entry named(List<SessionHistory.Entry> entries, File file) {
        return entries.stream().filter(entry -> entry.file.equals(file)).findFirst().orElseThrow(AssertionError::new);
    }
    public static void main(String[] args) throws Exception {
        Path root = Files.createTempDirectory("atv-history-test");
        Path directory = Files.createDirectory(root.resolve("sessions"));
        Path archiveDir = root.resolve("exports");
        AtomicLong wall = new AtomicLong(START), elapsed = new AtomicLong();
        CropState state = new CropState(123, START);
        SessionLog recorder = new SessionLog(directory.toFile(), wall::get, elapsed::get);
        recorder.start(SessionLog.json("app_version", "1.1.0"), state.snapshot(START));
        eq(true, recorder.active());
        wall.addAndGet(30_000); elapsed.addAndGet(30_000);
        recorder.finish(true, "diagnostics_stopped", () -> recorder.sample("end", SessionLog.json(), state.snapshot(wall.get())));
        eq(false, recorder.active());
        File normal = recorder.latest();
        List<String> normalLines = Files.readAllLines(normal.toPath());
        JSONObject footer = new JSONObject(normalLines.get(normalLines.size() - 1));
        eq("diagnostics_stopped", footer.getJSONObject("data").getString("reason"));
        eq(true, footer.getJSONObject("data").getBoolean("complete"));
        eq("end", new JSONObject(normalLines.get(normalLines.size() - 2)).getJSONObject("data").getString("phase"));
        byte[] original = Files.readAllBytes(normal.toPath());

        File old = fixture(directory, "1900000000000-legacy.jsonl",
            event("session_start", START - 60_000, 0L, SessionLog.json("schema", 1)),
            event("session_end", START - 30_000, null, SessionLog.json("complete", true)));
        File unfinished = fixture(directory, (START + 50_000) + "-crash.open",
            event("session_start", START + 50_000, 0L, SessionLog.json("schema", 1)),
            event("sample", START + 68_000, 18_000L, SessionLog.json()),
            "{invalid trailing line}");
        wall.addAndGet(9_000_000);
        new SessionLog(directory.toFile(), wall::get, elapsed::get);
        eq(false, unfinished.exists());
        File interrupted = directory.resolve((START + 50_000) + "-crash.interrupted.jsonl").toFile();
        File unknown = fixture(directory, "missing-evidence.jsonl", "{broken}");
        File fallback = fixture(directory, (START - 120_000) + "-fallback.jsonl", "{}");
        fixture(directory, "ignored.open", "{}");
        SessionHistory history = new SessionHistory(directory.toFile());
        List<SessionHistory.Entry> entries = history.list();
        eq(5, entries.size());
        eq(interrupted, entries.get(0).file);
        eq(normal, entries.get(1).file);
        eq(old, entries.get(2).file); // session_start is authoritative over file name
        eq(fallback, entries.get(3).file);
        eq(unknown, entries.get(4).file);
        eq(30_000L, named(entries, old).duration);
        eq(START + 30_000, named(entries, normal).end);
        eq((long) original.length, named(entries, normal).size);
        eq(false, named(entries, normal).interrupted);
        eq(true, named(entries, interrupted).interrupted);
        eq(-1L, named(entries, interrupted).end); // recovery time is not the end of recording
        eq(18_000L, named(entries, interrupted).duration);
        eq(true, named(entries, interrupted).durationMinimum);
        eq(-1L, named(entries, unknown).start);
        eq(-1L, named(entries, unknown).duration);
        eq(START - 120_000, named(entries, fallback).start);

        history.rename(normal, "  中文名 / Playback  ");
        eq("中文名 / Playback", named(new SessionHistory(directory.toFile()).list(), normal).name);
        eq(true, Arrays.equals(original, Files.readAllBytes(normal.toPath())));
        eq(normal, LogExport.resolve(directory.toFile(), LogExport.uri(normal)));
        eq(old, LogExport.resolve(directory.toFile(), LogExport.uri(old)));
        eq(unknown, LogExport.resolve(directory.toFile(), LogExport.uri(unknown)));
        history.rename(normal, "");
        eq(null, named(history.list(), normal).name);
        history.rename(normal, "Restored name");

        File archive = SessionArchive.create(archiveDir.toFile(), history, Arrays.asList(normal, interrupted, normal));
        eq(LogExport.ZIP_MIME, LogExport.documentIntent(archive).getType());
        Uri uri = LogExport.uri(archive);
        Intent share = LogExport.shareIntent(uri);
        eq(LogExport.ZIP_MIME, share.getType());
        eq(Intent.FLAG_GRANT_READ_URI_PERMISSION, share.getFlags());
        eq(archive, LogExport.resolveArchive(archiveDir.toFile(), uri));
        try (ZipFile zip = new ZipFile(archive)) {
            eq(2, zip.size());
            eq(true, Arrays.equals(original, zip.getInputStream(zip.getEntry(normal.getName())).readAllBytes()));
            eq(true, Arrays.equals(Files.readAllBytes(interrupted.toPath()),
                zip.getInputStream(zip.getEntry(interrupted.getName())).readAllBytes()));
        }
        ByteArrayOutputStream copied = new ByteArrayOutputStream();
        try (java.io.FileInputStream input = new java.io.FileInputStream(archive)) { LogExport.copy(input, copied); }
        eq(true, Arrays.equals(Files.readAllBytes(archive.toPath()), copied.toByteArray()));
        try {
            LogExport.resolve(directory.toFile(), uri);
            throw new AssertionError("Archive resolved as a session");
        } catch (IOException expected) { }
        try {
            LogExport.resolveArchive(archiveDir.toFile(), Uri.parse("content://" + LogExport.AUTHORITY + "/../" + LogExport.displayName(archive)));
            throw new AssertionError("Traversal accepted");
        } catch (IOException expected) { }
        history.delete(normal);
        eq(false, normal.exists());
        eq(false, new File(directory.toFile(), normal.getName() + ".name").exists());
        history.delete(interrupted);
        eq(3, history.list().size());
        eq(true, archive.isFile());
        try {
            SessionArchive.create(archiveDir.toFile(), history, Arrays.asList(old, normal));
            throw new AssertionError("Missing log accepted");
        } catch (IOException expected) { }
        eq(1, Objects.requireNonNull(archiveDir.toFile().list()).length);
        try {
            history.delete(new File(root.toFile(), old.getName()));
            throw new AssertionError("Outside file accepted");
        } catch (IOException expected) { }
        System.out.println("SessionHistoryTest passed: legacy/recovery metadata, start ordering, service stop, rename, deletion, original JSONL and ZIP exports");
    }
}
