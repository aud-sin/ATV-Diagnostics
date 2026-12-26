package com.atvdiagnostics;

import android.app.Activity;
import android.content.ClipData;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.net.Uri;

import java.io.File;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

final class LogExport {
    static final String MIME = "application/json";
    static final String ZIP_MIME = "application/zip";
    static final String AUTHORITY = "com.atvdiagnostics.sessions";
    private static final String STUB_PACKAGE = "com.android.tv.frameworkpackagestubs";

    static Intent documentIntent(File file) {
        return new Intent(Intent.ACTION_CREATE_DOCUMENT)
            .addCategory(Intent.CATEGORY_OPENABLE).setType(mime(file))
            .putExtra(Intent.EXTRA_TITLE, displayName(file));
    }

    static Intent shareIntent(Uri uri) {
        Intent intent = new Intent(Intent.ACTION_SEND).setType(mime(uri))
            .putExtra(Intent.EXTRA_STREAM, uri)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        intent.setClipData(ClipData.newRawUri("Log", uri));
        return intent;
    }

    static String displayName(File file) { return "atv-" + file.getName(); }

    static String mime(File file) { return file.getName().endsWith(".zip") ? ZIP_MIME : MIME; }
    static String mime(Uri uri) {
        String name = uri == null ? null : uri.getLastPathSegment();
        return name != null && name.endsWith(".zip") ? ZIP_MIME : MIME;
    }

    static boolean usable(ActivityInfo info) {
        return info != null && info.packageName != null && info.name != null
            && !STUB_PACKAGE.equals(info.packageName) && info.enabled && info.exported
            && info.applicationInfo != null && info.applicationInfo.enabled;
    }

    static List<ResolveInfo> handlers(Context context, Intent intent) {
        List<ResolveInfo> result = new ArrayList<>();
        Set<ComponentName> seen = new HashSet<>();
        try {
            for (ResolveInfo candidate : context.getPackageManager().queryIntentActivities(intent,
                    PackageManager.MATCH_DEFAULT_ONLY)) {
                ActivityInfo info = candidate.activityInfo;
                if (usable(info) && (info.permission == null ||
                        context.checkSelfPermission(info.permission) == PackageManager.PERMISSION_GRANTED)
                        && seen.add(component(candidate))) result.add(candidate);
            }
        } catch (RuntimeException e) {
            result.clear();
        }
        return result;
    }

    static ComponentName component(ResolveInfo info) {
        return new ComponentName(info.activityInfo.packageName, info.activityInfo.name);
    }

    static Uri destination(int result, Intent data) {
        return result == Activity.RESULT_OK && data != null && data.getData() != null
            && "content".equals(data.getData().getScheme()) ? data.getData() : null;
    }

    static Uri uri(File file) {
        return new Uri.Builder().scheme("content").authority(AUTHORITY)
            .appendPath(displayName(file)).build();
    }

    static File resolve(File directory, Uri uri) throws FileNotFoundException {
        return resolve(directory, uri, false);
    }

    static File resolveArchive(File directory, Uri uri) throws FileNotFoundException {
        return resolve(directory, uri, true);
    }

    private static File resolve(File directory, Uri uri, boolean archive) throws FileNotFoundException {
        if (uri == null || !"content".equals(uri.getScheme()) || !AUTHORITY.equals(uri.getEncodedAuthority())
                || uri.getQuery() != null || uri.getFragment() != null)
            throw new FileNotFoundException("Invalid session URI");
        String segment = uri.getLastPathSegment();
        String name = segment != null && segment.startsWith("atv-") ? segment.substring(4) : null;
        String uuid = "[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}";
        boolean validName = name != null && (archive ? name.matches("batch-" + uuid + "\\.zip")
            : name.endsWith(".jsonl") && name.indexOf('/') < 0 && name.indexOf('\\') < 0 && name.indexOf('\0') < 0);
        if (!validName || !("/" + Uri.encode(segment)).equals(uri.getEncodedPath()))
            throw new FileNotFoundException("Invalid session name");
        File file = new File(directory, name);
        try {
            File expected = new File(directory.getCanonicalFile(), name);
            if (!expected.equals(file.getCanonicalFile()) || !file.isFile())
                throw new FileNotFoundException("Session unavailable");
            return file;
        } catch (IOException | SecurityException e) {
            throw new FileNotFoundException("Session unavailable");
        }
    }

    static void copy(InputStream input, OutputStream output) throws IOException {
        if (output == null) throw new IOException("Cannot open export");
        byte[] buffer = new byte[16384];
        int count;
        while ((count = input.read(buffer)) != -1) output.write(buffer, 0, count);
    }

    static void requireReadMode(String mode) throws FileNotFoundException {
        if (!"r".equals(mode)) throw new FileNotFoundException("Read-only session");
    }
}
