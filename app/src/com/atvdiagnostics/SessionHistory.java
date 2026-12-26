package com.atvdiagnostics;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Metadata for finalized private JSONL files. Display names are independent of file identity. */
final class SessionHistory {
    static final class Entry {
        final File file;
        final String name;
        final long start, end, duration, size, modified;
        final boolean interrupted, durationMinimum;

        Entry(File file, String name, long start, long end, long duration, boolean interrupted,
              boolean durationMinimum) {
            this.file = file;
            this.name = name;
            this.start = start;
            this.end = end;
            this.duration = duration;
            this.interrupted = interrupted;
            this.durationMinimum = durationMinimum;
            size = file.length();
            modified = file.lastModified();
        }
    }

    private final File directory;
    private final Map<File, Entry> cache = new HashMap<>();

    SessionHistory(File directory) { this.directory = directory; }

    synchronized List<Entry> list() {
        List<Entry> entries = new ArrayList<>();
        File[] files = directory.listFiles((dir, name) -> name.endsWith(".jsonl"));
        if (files != null) for (File file : files) {
            try { requireFile(file); }
            catch (IOException e) { continue; }
            Entry entry = cache.get(file);
            if (entry == null || entry.size != file.length() || entry.modified != file.lastModified()) {
                entry = read(file);
                cache.put(file, entry);
            }
            entries.add(entry);
        }
        cache.keySet().retainAll(entries.stream().map(e -> e.file).collect(java.util.stream.Collectors.toSet()));
        entries.sort(Comparator.comparingLong((Entry e) -> e.start).reversed()
            .thenComparing(e -> e.file.getName(), Comparator.reverseOrder()));
        return entries;
    }

    private static long timestamp(JSONObject line) {
        try { return Instant.parse(line.getString("utc")).toEpochMilli(); }
        catch (JSONException | java.time.DateTimeException e) { return -1; }
    }

    private Entry read(File file) {
        long start = -1, end = -1, duration = -1, lastElapsed = -1;
        boolean complete = false, footer = false;
        try (BufferedReader reader = Files.newBufferedReader(file.toPath(), StandardCharsets.UTF_8)) {
            String text;
            while ((text = reader.readLine()) != null) {
                try {
                    JSONObject line = new JSONObject(text);
                    String type = line.optString("type");
                    if ("session_start".equals(type) && start < 0) start = timestamp(line);
                    long elapsed = line.optLong("elapsed_ms", -1);
                    if ("session_end".equals(type)) {
                        footer = true;
                        JSONObject data = line.optJSONObject("data");
                        boolean recovered = data != null && data.optBoolean("timestamp_is_recovery_time");
                        complete = data != null && data.optBoolean("complete") && !recovered;
                        end = recovered ? -1 : timestamp(line);
                        duration = recovered ? -1 : elapsed;
                    } else if (elapsed >= 0) lastElapsed = Math.max(lastElapsed, elapsed);
                } catch (JSONException ignored) { /* A damaged line must not hide the file. */ }
            }
        } catch (IOException ignored) { /* Retain available metadata and file size. */ }
        if (start < 0) {
            try { start = Long.parseLong(file.getName().split("-", 2)[0]); }
            catch (NumberFormatException ignored) { }
        }
        if (duration < 0 && start >= 0 && end >= start) duration = end - start;
        boolean minimum = duration < 0 && lastElapsed > 0;
        if (minimum) duration = lastElapsed;
        String name = null;
        try {
            File sidecar = sidecar(file);
            if (sidecar.isFile()) name = new String(Files.readAllBytes(sidecar.toPath()), StandardCharsets.UTF_8).trim();
        } catch (IOException ignored) { }
        if (name != null && name.isEmpty()) name = null;
        return new Entry(file, name, start, end, duration,
            !footer || !complete || file.getName().endsWith(".interrupted.jsonl"), minimum);
    }

    private File sidecar(File file) { return new File(directory, file.getName() + ".name"); }

    synchronized void rename(File file, String name) throws IOException {
        requireFile(file);
        String value = name.trim();
        if (value.length() > 80) throw new IOException("Name too long");
        File target = sidecar(file);
        if (value.isEmpty()) Files.deleteIfExists(target.toPath());
        else {
            File temporary = File.createTempFile("display-", ".tmp", directory);
            try {
                Files.write(temporary.toPath(), value.getBytes(StandardCharsets.UTF_8));
                Files.move(temporary.toPath(), target.toPath(), StandardCopyOption.ATOMIC_MOVE,
                    StandardCopyOption.REPLACE_EXISTING);
            } finally { Files.deleteIfExists(temporary.toPath()); }
        }
        cache.remove(file);
    }

    synchronized void delete(File file) throws IOException {
        requireFile(file);
        Files.delete(file.toPath());
        cache.remove(file);
        // The original file is already deleted; stale display metadata cannot recreate it.
        try { Files.deleteIfExists(sidecar(file).toPath()); } catch (IOException ignored) { }
    }

    void requireFile(File file) throws IOException {
        if (file == null || !file.getName().endsWith(".jsonl") || file.getName().indexOf('\\') >= 0 || !file.isFile()
                || !new File(directory.getCanonicalFile(), file.getName()).equals(file.getCanonicalFile())
                || !file.getAbsoluteFile().equals(new File(directory.getAbsoluteFile(), file.getName())))
            throw new FileNotFoundException("Session unavailable");
    }
}
