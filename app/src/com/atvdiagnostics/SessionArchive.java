package com.atvdiagnostics;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/** Private snapshot for batch export. ZIP entries retain their original JSONL names and bytes. */
final class SessionArchive {
    static File create(File directory, SessionHistory history, List<File> files) throws IOException {
        if (files.isEmpty()) throw new IOException("No sessions selected");
        if (!directory.isDirectory() && !directory.mkdirs()) throw new IOException("Export directory");
        File[] old = directory.listFiles((dir, name) -> name.matches("batch-[0-9a-f-]+\\.zip"));
        if (old != null) for (File file : old) {
            if (System.currentTimeMillis() - file.lastModified() > 7L * 24 * 60 * 60 * 1000) file.delete();
        }
        File archive = new File(directory, "batch-" + UUID.randomUUID() + ".zip");
        try {
            Set<String> names = new HashSet<>();
            try (ZipOutputStream zip = new ZipOutputStream(new FileOutputStream(archive))) {
                for (File file : files) {
                    history.requireFile(file);
                    if (!names.add(file.getName())) continue;
                    zip.putNextEntry(new ZipEntry(file.getName()));
                    try (FileInputStream input = new FileInputStream(file)) { LogExport.copy(input, zip); }
                    zip.closeEntry();
                }
            }
            return archive;
        } catch (IOException | RuntimeException e) {
            archive.delete();
            throw e;
        }
    }
}
