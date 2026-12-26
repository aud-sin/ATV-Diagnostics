package com.atvdiagnostics;

import java.util.Locale;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Windowed device RX throughput, reset whenever the observed playback context changes. */
final class ReceiveRate {
    static final long HISTORY_MS = 30_000;
    private static final int MAX_POINTS = 31;
    static final class Point {
        final long elapsedMs;
        final Double mbps;

        Point(long elapsedMs, Double mbps) {
            this.elapsedMs = elapsedMs;
            this.mbps = mbps;
        }
    }

    private long session = -1;
    private long bytes = -1;
    private long time;
    private String value;
    private final ArrayDeque<Point> history = new ArrayDeque<>();
    private boolean counterUnavailable;

    void sample(CropState.Snapshot snapshot, long totalBytes, long elapsedMs) {
        if (snapshot.dimensions == null) {
            session = -1;
            bytes = -1;
            value = null;
            history.clear();
            counterUnavailable = false;
            return;
        }
        if (session != snapshot.session || elapsedMs <= time) {
            history.clear();
            bytes = -1;
        }
        long interval = elapsedMs - time;
        Double mbps = null;
        if (session == snapshot.session && bytes >= 0 && totalBytes >= bytes
                && interval > 0 && interval <= 5000) {
            mbps = (totalBytes - bytes) * 8.0 / interval / 1000;
        }
        value = mbps == null ? null : String.format(Locale.US, "%.2f Mbps", mbps);
        counterUnavailable = totalBytes < 0;
        session = snapshot.session;
        bytes = counterUnavailable ? -1 : totalBytes;
        time = elapsedMs;
        history.addLast(new Point(elapsedMs, mbps));
        while (history.size() > MAX_POINTS || history.peekFirst().elapsedMs < elapsedMs - HISTORY_MS)
            history.removeFirst();
    }

    String value(CropState.Snapshot snapshot) {
        return snapshot.dimensions != null && session == snapshot.session ? value : null;
    }

    String hudValue(CropState.Snapshot snapshot) {
        String current = value(snapshot);
        // Preserve R07's log formatting, while distinguishing tiny positive HUD readings from zero.
        if ("0.00 Mbps".equals(current) && history.peekLast().mbps > 0) return "<0.01 Mbps";
        return current;
    }

    boolean unavailable(CropState.Snapshot snapshot) {
        return snapshot.dimensions != null && session == snapshot.session && counterUnavailable;
    }

    List<Point> history(CropState.Snapshot snapshot) {
        return snapshot.dimensions != null && session == snapshot.session
            ? new ArrayList<>(history) : Collections.emptyList();
    }

    // A 32 Mbps floor and doubled ranges avoid a rescale on every small fluctuation.
    static double axisMax(List<Point> points) {
        double ceiling = 32;
        for (Point point : points) {
            if (point.mbps == null) continue;
            while (point.mbps * 1.05 > ceiling) ceiling *= 2;
        }
        return ceiling;
    }
}
