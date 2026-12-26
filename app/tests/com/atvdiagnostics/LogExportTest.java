package com.atvdiagnostics;

import android.app.Activity;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.content.pm.ApplicationInfo;
import android.net.Uri;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Objects;

public final class LogExportTest {
    private static void equal(Object expected, Object actual) {
        if (!Objects.equals(expected, actual)) throw new AssertionError(expected + " != " + actual);
    }

    private interface FailingOperation { void run() throws IOException; }

    private static void rejects(FailingOperation operation) throws Exception {
        try {
            operation.run();
            throw new AssertionError("Expected IOException");
        } catch (IOException expected) { }
    }

    public static void main(String[] args) throws Exception {
        ActivityInfo info = new ActivityInfo();
        info.packageName = "com.android.tv.frameworkpackagestubs";
        info.name = "Picker";
        info.enabled = true;
        info.exported = true;
        info.applicationInfo = new ApplicationInfo();
        info.applicationInfo.enabled = true;
        equal(false, LogExport.usable(info));
        info.packageName = "example.filepicker";
        equal(true, LogExport.usable(info));
        info.exported = false;
        equal(false, LogExport.usable(info));
        info.exported = true;
        info.enabled = false;
        equal(false, LogExport.usable(info));
        info.enabled = true;
        info.applicationInfo.enabled = false;
        equal(false, LogExport.usable(info));
        equal(false, LogExport.usable(null));

        Path directory = Files.createTempDirectory("export-test");
        String stem = "1600000000000-12345678-1234-1234-1234-123456789abc";
        File file = directory.resolve(stem + ".jsonl").toFile();
        byte[] log = "{\"type\":\"session_end\"}\n".getBytes("UTF-8");
        Files.write(file.toPath(), log);
        Uri uri = LogExport.uri(file);
        equal("content", uri.getScheme());
        equal(LogExport.AUTHORITY, uri.getAuthority());
        equal("atv-" + file.getName(), uri.getLastPathSegment());
        equal(file, LogExport.resolve(directory.toFile(), uri));
        File interrupted = directory.resolve(stem + ".interrupted.jsonl").toFile();
        Files.write(interrupted.toPath(), log);
        equal(interrupted, LogExport.resolve(directory.toFile(), LogExport.uri(interrupted)));

        Intent document = LogExport.documentIntent(file);
        equal(Intent.ACTION_CREATE_DOCUMENT, document.getAction());
        equal("application/json", document.getType());
        equal(true, document.hasCategory(Intent.CATEGORY_OPENABLE));
        equal("atv-" + file.getName(), document.getStringExtra(Intent.EXTRA_TITLE));
        Intent share = LogExport.shareIntent(uri);
        equal(Intent.ACTION_SEND, share.getAction());
        equal("application/json", share.getType());
        equal(uri, share.getParcelableExtra(Intent.EXTRA_STREAM));
        equal(uri, share.getClipData().getItemAt(0).getUri());
        equal(Intent.FLAG_GRANT_READ_URI_PERMISSION, share.getFlags());
        equal(false, share.hasExtra(Intent.EXTRA_TEXT));

        Intent result = new Intent().setData(Uri.parse("content://example/document/1"));
        equal(null, LogExport.destination(Activity.RESULT_CANCELED, result));
        equal(null, LogExport.destination(Activity.RESULT_OK, null));
        equal(null, LogExport.destination(Activity.RESULT_OK, new Intent()));
        equal(null, LogExport.destination(Activity.RESULT_OK, new Intent().setData(Uri.parse("file:///tmp/log"))));
        equal(result.getData(), LogExport.destination(Activity.RESULT_OK, result));
        try (java.util.stream.Stream<Path> files = Files.list(directory)) {
            equal(2L, files.count());
        }

        String root = "content://" + LogExport.AUTHORITY + "/";
        String exportedName = LogExport.displayName(file);
        for (String invalid : Arrays.asList(root + "../" + exportedName,
                root + "%2e%2e%2f" + exportedName, root + "nested/" + exportedName,
                root + exportedName + "?extra=1", root + exportedName + "#fragment",
                root + "atv-" + stem + ".open", root + "atv-preferences.xml", root + "atv-missing.jsonl",
                "content://other/" + file.getName(), "file:///" + file.getName())) {
            rejects(() -> LogExport.resolve(directory.toFile(), Uri.parse(invalid)));
        }
        LogExport.requireReadMode("r");
        for (String mode : Arrays.asList("w", "rw", "rwt", "wa", null))
            rejects(() -> LogExport.requireReadMode(mode));

        ByteArrayOutputStream output = new ByteArrayOutputStream();
        LogExport.copy(new ByteArrayInputStream(log), output);
        equal(true, Arrays.equals(log, output.toByteArray()));
        rejects(() -> LogExport.copy(new ByteArrayInputStream(log), null));
        rejects(() -> LogExport.copy(new ByteArrayInputStream(log), new OutputStream() {
            @Override public void write(int value) throws IOException { throw new IOException("write failure"); }
        }));
        equal(true, Arrays.equals(log, Files.readAllBytes(file.toPath())));
        Files.delete(file.toPath());
        rejects(() -> LogExport.resolve(directory.toFile(), uri));
        Files.delete(interrupted.toPath());
        Files.delete(directory);
        System.out.println("LogExportTest passed");
    }
}
