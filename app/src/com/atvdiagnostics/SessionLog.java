package com.atvdiagnostics;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Arrays;
import java.util.Comparator;
import java.util.UUID;
import java.util.function.LongSupplier;

/** One private, durable JSON Lines file per manually started session. */
final class SessionLog {
    private final File directory;
    private final LongSupplier wallClock, elapsedClock;
    private File activeFile;
    private FileOutputStream output;
    private long startWall, startElapsed;
    private String error;

    SessionLog(File directory, LongSupplier wallClock, LongSupplier elapsedClock) {
        this.directory = directory;
        this.wallClock = wallClock;
        this.elapsedClock = elapsedClock;
        recover();
    }

    static JSONObject json(Object... pairs) {
        JSONObject object = new JSONObject();
        try {
            for (int i = 0; i < pairs.length; i += 2)
                object.put((String) pairs[i], pairs[i + 1] == null ? JSONObject.NULL : pairs[i + 1]);
        } catch (JSONException e) {
            throw new IllegalArgumentException(e);
        }
        return object;
    }

    static String utc(long millis) {
        return millis == 0 ? null : Instant.ofEpochMilli(millis).toString();
    }

    synchronized boolean active() { return output != null; }
    synchronized long durationMs() { return active() ? elapsedClock.getAsLong() - startElapsed : 0; }
    synchronized String error() { return error; }

    synchronized void start(JSONObject metadata, CropState.Snapshot snapshot) {
        if (active()) return;
        error = null;
        recover();
        if (error != null) return;
        try {
            if (!directory.isDirectory() && !directory.mkdirs()) throw new IOException("session directory");
            startWall = wallClock.getAsLong();
            startElapsed = elapsedClock.getAsLong();
            activeFile = new File(directory, startWall + "-" + UUID.randomUUID() + ".open");
            output = new FileOutputStream(activeFile);
            append("session_start", json("schema", 1, "metadata", metadata));
            diagnostic("snapshot", snapshot);
        } catch (IOException | RuntimeException e) {
            fail(e);
        }
    }

    synchronized void diagnostic(String type, CropState.Snapshot snapshot) {
        if (!active()) return;
        // Logcat catch-up can contain records predating the manual start.
        String origin = "state_event".equals(type) && snapshot.eventTime >= startWall
            ? "event_during_session" : "previous_observation";
        write(type, json("origin", origin, "diagnostics", diagnostics(snapshot)));
    }

    synchronized void sample(String phase, JSONObject network, CropState.Snapshot snapshot) {
        if (active()) write("sample", json("phase", phase, "network", network, "diagnostics", diagnostics(snapshot)));
    }

    synchronized void cdn(String reason, CdnConnectionState.Observation observation, CdnEvidence.Location location) {
        if (!active()) return;
        CdnEvidence.Attribution a = observation == null ? null : observation.attribution;
        write("cdn_observation", json("reason", reason, "playback_context", observation == null ? null : observation.context,
            "observed_utc", observation == null ? null : utc(observation.time),
            "scope", observation == null ? null : "most_recent_media_related_connection",
            "connection_state", observation == null ? null : observation.connectionState,
            "media_evidence", observation == null ? null : observation.mediaEvidence,
            "peer_address_public", observation == null ? null : CdnEvidence.publicAddress(observation.remote),
            "peer_route_candidate", observation == null ? null : observation.directCandidate,
            "provider", a == null || a.provider == null ? null : a.provider.label,
            "provider_source", a == null ? null : a.source,
            "provider_confidence", a == null ? "UNKNOWN" : a.confidence.name(),
            "location_source", location == null ? null : location.source,
            "location_confidence", location == null ? "UNKNOWN" : location.confidence.name(),
            "city", location == null ? null : location.city, "region", location == null ? null : location.region,
            "country_code", location == null ? null : location.countryCode,
            "country", location == null ? null : location.country,
            "estimated", location == null ? null : location.estimated));
    }

    static JSONObject diagnostics(CropState.Snapshot s) {
        String[] crop = s.dimensions == null ? null : s.dimensions.split("×");
        String status = s.dimensions != null ? "observed" :
            ("格式无效".equals(s.status) ? "invalid" :
                s.session == 0 ? "unknown" : "cleared_or_waiting");
        String range = s.dynamicRange;
        if (range != null && range.startsWith("Dolby Vision")) range = "Dolby Vision (decoder identified)";
        return json("playback_context", s.session, "playback", s.playback,
            "event_kind", s.eventKind, "event_utc", utc(s.eventTime),
            "video_state", status, "status_detail", s.status,
            "crop_width", crop == null ? null : Integer.valueOf(crop[0]),
            "crop_height", crop == null ? null : Integer.valueOf(crop[1]),
            "buffer_width", s.bufferWidth, "buffer_height", s.bufferHeight,
            "video_observed_utc", utc(s.observed), "decoder_name", s.decoderName,
            "decoder_state", s.decoderName == null ? "unknown" :
                s.dimensions == null ? "awaiting_video_format" : "observed",
            "decoder_type", s.decoderType, "decoder_observed_utc", utc(s.decoderObserved),
            "dynamic_range", range, "color_transfer_code", s.transferCode,
            "color_transfer", s.transfer, "frame_rate", s.frameRate,
            "audio_state", s.audioOutput == null ? "unknown" : "observed",
            "audio_output", s.audioOutput, "audio_channels", s.audioChannels,
            "audio_sample_rate_hz", s.audioSampleRate, "audio_observed_utc", utc(s.audioObserved));
    }

    synchronized void stop(boolean normal, String reason) {
        if (!active()) return;
        try {
            append("session_end", json("complete", normal, "reason", reason));
            output.close();
            output = null;
            finalizeFile(activeFile, normal);
            activeFile = null;
        } catch (IOException | RuntimeException e) {
            fail(e);
        }
    }

    synchronized void finish(boolean normal, String reason, Runnable finalSample) {
        if (!active()) return;
        boolean complete = normal;
        try {
            if (normal && finalSample != null) finalSample.run();
        } catch (RuntimeException e) {
            complete = false;
        } finally {
            stop(complete, reason);
        }
    }

    private void write(String type, JSONObject data) {
        try {
            append(type, data);
        } catch (IOException | RuntimeException e) {
            fail(e);
        }
    }

    private void append(String type, JSONObject data) throws IOException {
        JSONObject line = json("type", type, "utc", utc(wallClock.getAsLong()),
            "elapsed_ms", elapsedClock.getAsLong() - startElapsed, "data", data);
        writeLine(output, line);
    }

    private static void writeLine(FileOutputStream stream, JSONObject line) throws IOException {
        stream.write((line.toString() + "\n").getBytes(StandardCharsets.UTF_8));
        stream.getFD().sync();
    }

    private void fail(Exception failure) {
        error = failure.getClass().getSimpleName();
        if (output != null) {
            try { output.close(); } catch (IOException ignored) { }
        }
        output = null;
        activeFile = null;
        // Keep the .open file for recovery, including all durable complete lines.
        recover();
    }

    private void finalizeFile(File file, boolean normal) throws IOException {
        String name = file.getName().replace(".open", normal ? ".jsonl" : ".interrupted.jsonl");
        if (!file.renameTo(new File(directory, name))) throw new IOException("session rename");
    }

    private void recover() {
        File[] files = directory.listFiles((dir, name) -> name.endsWith(".open"));
        if (files == null) return;
        for (File file : files) {
            try {
                JSONObject last = trimIncompleteLine(file);
                boolean ended = last != null && "session_end".equals(last.optString("type"));
                JSONObject data = ended ? last.optJSONObject("data") : null;
                boolean complete = data != null && data.optBoolean("complete");
                if (!ended) {
                    try (FileOutputStream stream = new FileOutputStream(file, true)) {
                        writeLine(stream, json("type", "session_end", "utc", utc(wallClock.getAsLong()),
                            "elapsed_ms", null, "data", json("complete", false,
                                "reason", "interrupted", "timestamp_is_recovery_time", true)));
                    }
                }
                finalizeFile(file, complete);
            } catch (IOException | JSONException e) {
                error = e.getClass().getSimpleName();
            }
        }
    }

    // A killed process may leave a partial UTF-8 JSON line; preserve all preceding lines.
    private static JSONObject trimIncompleteLine(File file) throws IOException, JSONException {
        try (RandomAccessFile stream = new RandomAccessFile(file, "rw")) {
            long end = stream.length();
            while (end > 0) {
                stream.seek(end - 1);
                if (stream.read() == '\n') break;
                end--;
            }
            stream.setLength(end);
            if (end == 0) return null;
            long start = end - 1;
            while (start > 0) {
                stream.seek(start - 1);
                if (stream.read() == '\n') break;
                start--;
            }
            byte[] line = new byte[(int) (end - start - 1)];
            stream.seek(start);
            stream.readFully(line);
            try { return new JSONObject(new String(line, StandardCharsets.UTF_8)); }
            catch (JSONException e) { return null; }
        }
    }

    synchronized File latest() {
        File[] files = directory.listFiles((dir, name) -> name.endsWith(".jsonl"));
        if (files == null || files.length == 0) return null;
        return Arrays.stream(files).max(Comparator.comparing(File::getName)).orElse(null);
    }
}
