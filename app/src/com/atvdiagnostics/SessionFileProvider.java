package com.atvdiagnostics;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import android.provider.OpenableColumns;

import java.io.File;
import java.io.FileNotFoundException;

/** Grants access to individual finalized session logs through temporary URI permissions. */
public final class SessionFileProvider extends ContentProvider {
    @Override public boolean onCreate() { return true; }

    private File session(Uri uri) throws FileNotFoundException {
        if (LogExport.ZIP_MIME.equals(LogExport.mime(uri)))
            return LogExport.resolveArchive(new File(getContext().getCacheDir(), "session-exports"), uri);
        return LogExport.resolve(new File(getContext().getFilesDir(), "sessions"), uri);
    }

    @Override public String getType(Uri uri) {
        try { return LogExport.mime(session(uri)); }
        catch (FileNotFoundException e) { return null; }
    }

    @Override public ParcelFileDescriptor openFile(Uri uri, String mode) throws FileNotFoundException {
        LogExport.requireReadMode(mode);
        return ParcelFileDescriptor.open(session(uri), ParcelFileDescriptor.MODE_READ_ONLY);
    }

    @Override public Cursor query(Uri uri, String[] projection, String selection,
                                  String[] selectionArgs, String sortOrder) {
        File file;
        try { file = session(uri); }
        catch (FileNotFoundException e) { throw new IllegalArgumentException("Session unavailable", e); }
        String[] columns = projection == null
            ? new String[]{OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE} : projection;
        MatrixCursor cursor = new MatrixCursor(columns, 1);
        Object[] values = new Object[columns.length];
        for (int i = 0; i < columns.length; i++) {
            if (OpenableColumns.DISPLAY_NAME.equals(columns[i])) values[i] = LogExport.displayName(file);
            else if (OpenableColumns.SIZE.equals(columns[i])) values[i] = file.length();
        }
        cursor.addRow(values);
        return cursor;
    }

    @Override public Uri insert(Uri uri, ContentValues values) { throw new UnsupportedOperationException(); }
    @Override public int update(Uri uri, ContentValues values, String selection, String[] args) {
        throw new UnsupportedOperationException();
    }
    @Override public int delete(Uri uri, String selection, String[] args) {
        throw new UnsupportedOperationException();
    }
}
