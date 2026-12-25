package com.atvdiagnostics;

import org.json.JSONObject;
import org.json.JSONArray;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;

public final class SessionLogTest {
    private static final long START = 1600000000000L;
    private static final int UID = 10042;
    private static final long DURATION = 1_200_000L;
    private static final long RX_START = 1_000_000_000L, RX_END = 2_500_000_000L;

    private static void equals(Object expected, Object actual) {
        if (!java.util.Objects.equals(expected, actual)) throw new AssertionError(expected + " != " + actual);
    }

    private static JSONObject data(File file, int line) throws Exception {
        return new JSONObject(Files.readAllLines(file.toPath(), StandardCharsets.UTF_8).get(line)).getJSONObject("data");
    }

    public static void main(String[] args) throws Exception {
        Path dir = Files.createTempDirectory("atv-session-test-");
        AtomicLong wall = new AtomicLong(START);
        AtomicLong elapsed = new AtomicLong(500000);
        CropState state = new CropState(UID, START - 1000);
        state.accept(String.format(java.util.Locale.US, "%d.500 %d 20 21 I Luna: AndroidRender.cpp:425 <W> format changed to: ",
            (START - 500) / 1000, UID)
            + "mime: string(video/raw), width: int32(3840), height: int32(2160), crop: Rect(0, 0, 3839, 1919), "
            + "color-transfer: int32(3), secret: string(https://example.invalid/token=secret)", START);
        SessionLog log = new SessionLog(dir.toFile(), wall::get, elapsed::get);
        log.start(SessionLog.json("app_version", "1.0.0"), state.snapshot(START));
        equals(true, log.active());
        log.start(SessionLog.json("app_version", "duplicate start"), state.snapshot(START));
        PhysicalNetwork.Counter first = new PhysicalNetwork.Counter("kernel", "wlan0", RX_START, elapsed.get());
        log.sample("start", network(null, first, wall.get()), state.snapshot(wall.get()));
        wall.addAndGet(DURATION);
        elapsed.addAndGet(DURATION);
        PhysicalNetwork.Counter last = new PhysicalNetwork.Counter("kernel", "wlan0", RX_END, elapsed.get());
        log.sample("end", network(first, last, wall.get()), state.snapshot(wall.get()));
        equals(DURATION, log.durationMs());
        state.accept(String.format(java.util.Locale.US, "%d.%03d %d 20 21 I Luna: [HlsPlayer] Player.stop, account=secret",
            wall.get() / 1000, wall.get() % 1000, UID), wall.get());
        log.diagnostic("state_event", state.snapshot(wall.get()));
        log.stop(true, "user_stop");
        log.stop(true, "duplicate");
        equals(false, log.active());
        File saved = log.latest();
        List<String> lines = Files.readAllLines(saved.toPath(), StandardCharsets.UTF_8);
        equals(6, lines.size());
        for (String line : lines) {
            new JSONObject(line);
            if (line.contains("secret") || line.contains("example.invalid"))
                throw new AssertionError("Sensitive source data leaked");
        }
        equals("previous_observation", data(saved, 1).getString("origin"));
        JSONObject diagnostic = data(saved, 1).getJSONObject("diagnostics");
        equals(3840, diagnostic.getInt("crop_width"));
        equals(1920, diagnostic.getInt("crop_height"));
        equals(2160, diagnostic.getInt("buffer_height"));
        equals(true, diagnostic.isNull("dynamic_range"));
        equals(RX_END, data(saved, 3).getJSONObject("network")
            .getJSONArray("interfaces").getJSONObject(0).getLong("rx_bytes"));
        equals(DURATION, new JSONObject(lines.get(3)).getLong("elapsed_ms"));
        equals("event_during_session", data(saved, 4).getString("origin"));
        equals("stopped", data(saved, 4).getJSONObject("diagnostics").getString("playback"));
        equals(true, data(saved, 5).getBoolean("complete"));

        // Simulate a killed process after a durable first line and partial last line.
        Path partial = dir.resolve((START + 9999) + "-crash.open");
        Files.write(partial, (lines.get(0) + "\n{\"type\":").getBytes(StandardCharsets.UTF_8));
        SessionLog recovered = new SessionLog(dir.toFile(), wall::get, elapsed::get);
        File interrupted = recovered.latest();
        equals(true, interrupted.getName().endsWith(".interrupted.jsonl"));
        equals(false, Files.exists(partial));
        equals(2, Files.readAllLines(interrupted.toPath()).size());
        equals(false, data(interrupted, 1).getBoolean("complete"));
        equals(true, data(interrupted, 1).getBoolean("timestamp_is_recovery_time"));
        equals(true, new JSONObject(Files.readAllLines(interrupted.toPath()).get(1)).isNull("elapsed_ms"));

        // A process killed between writing the normal footer and renaming retains a complete file.
        Path finished = dir.resolve((START + 10000) + "-finished.open");
        Files.write(finished, (String.join("\n", lines) + "\n").getBytes(StandardCharsets.UTF_8));
        SessionLog renamed = new SessionLog(dir.toFile(), wall::get, elapsed::get);
        equals((START + 10000) + "-finished.jsonl", renamed.latest().getName());
        equals(6, Files.readAllLines(renamed.latest().toPath()).size());

        testNetwork();
        System.out.println("Session JSONL, interrupted recovery, state privacy and physical RX interval tests passed");
        System.out.println("Offline JSONL sample: " + saved.getAbsolutePath());
    }

    private static JSONObject network(PhysicalNetwork.Counter old, PhysicalNetwork.Counter current, long wall) {
        JSONObject reading = SessionLog.json("interface", "wlan0", "source", current.source,
            "sysfs_path", current.identity, "sample_utc", SessionLog.utc(wall),
            "elapsed_realtime_ms", current.elapsed, "rx_bytes", current.bytes,
            "receive_interval", PhysicalNetwork.interval(old, current));
        return SessionLog.json("interfaces", new JSONArray().put(reading));
    }

    private static void testNetwork() throws Exception {
        equals(true, PhysicalNetwork.physical("wlan0", "/sys/devices/platform/wifi/net/wlan0", false));
        equals(true, PhysicalNetwork.physical("eth0", null, true));
        equals(false, PhysicalNetwork.physical("tun0", "/sys/devices/virtual/net/tun0", true));
        equals(false, PhysicalNetwork.physical("dummy0", null, true));
        equals(false, PhysicalNetwork.physical("unknown0", null, false));
        PhysicalNetwork.Counter start = new PhysicalNetwork.Counter("kernel", "wlan0", RX_START, 500);
        PhysicalNetwork.Counter end = new PhysicalNetwork.Counter("kernel", "wlan0", RX_END, 500 + DURATION);
        JSONObject result = PhysicalNetwork.interval(start, end);
        equals(RX_END - RX_START, result.getLong("rx_delta_bytes"));
        equals(DURATION, result.getLong("interval_ms"));
        if (Math.abs(result.getDouble("rx_mbps") - 10.0) > 0.0001)
            throw new AssertionError("Physical RX mean mismatch");
        equals("long_interval", result.getString("issue"));
        equals("counter_or_clock_reset", PhysicalNetwork.interval(end, start).getString("issue"));
        equals("counter_source_or_interface_changed", PhysicalNetwork.interval(start,
            new PhysicalNetwork.Counter("traffic_stats_interface", "wlan0", 7000000000L, 6000)).getString("issue"));
        equals(true, PhysicalNetwork.interval(null, end).isNull("rx_delta_bytes"));
        equals(true, PhysicalNetwork.interval(start, null).isNull("rx_mbps"));
    }
}
