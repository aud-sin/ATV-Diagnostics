package com.atvdiagnostics;

import java.util.List;
import java.util.Objects;

public final class HudV4Test {
    private static void equal(Object expected, Object actual) {
        if (!Objects.equals(expected, actual)) throw new AssertionError(expected + " != " + actual);
    }

    private static CropState.Snapshot snapshot(long session, String dimensions) {
        return new CropState.Snapshot(dimensions, null, null, null, null, null, null,
            0, "", session, null, null, null, null, null, 0, 0, null, 0, "unknown");
    }

    private static void geometry(int width, int height, float density, int expectedWidth,
                                 int expectedHeight, int expectedRight, int expectedTop, int expectedCorner) {
        float unit = HudStyle.designDp(width / density, height / density) * density;
        equal(expectedWidth, Math.round(HudStyle.WIDTH * unit));
        equal(expectedHeight, Math.round(HudStyle.MIN_HEIGHT * unit));
        equal(expectedRight, Math.round(HudStyle.RIGHT * unit));
        equal(expectedTop, Math.round(HudStyle.TOP * unit));
        equal(expectedCorner, Math.round(HudStyle.CORNER * unit));
    }

    private static void color(String observed, HudStyle.Range expected, int fg) {
        HudStyle.Range result = HudStyle.Range.of(observed);
        equal(expected, result);
        equal(fg, result.foreground);
    }

    private static void presentation() {
        geometry(1920, 1080, 2, 460, 240, 80, 40, 26);
        geometry(1920, 1080, 1.5f, 460, 240, 80, 40, 26);
        geometry(3840, 2160, 3, 920, 480, 160, 80, 52);
        geometry(1280, 720, 1, 307, 160, 53, 27, 17);
        color("Dolby Vision（解码器识别）", HudStyle.Range.DOLBY_VISION, 0xFFEEE6FF);
        color("HDR10", HudStyle.Range.HDR10, 0xFFD8EDFF);
        color("HDR10+", HudStyle.Range.HDR10_PLUS, 0xFFC9F4EF);
        color("HLG (HDR)", HudStyle.Range.HLG, 0xFFFFE7BA);
        color("SDR", HudStyle.Range.SDR, 0xFFF1F3F5);
        color(null, HudStyle.Range.UNKNOWN, 0xFFD8DCE0);
        color("PQ (HDR)", HudStyle.Range.HDR_UNKNOWN, 0xFFD8DCE0);
        equal(HudStyle.Range.UNKNOWN, HudStyle.Range.of("unsupported"));
        equal("HEVC", HudStyle.codecName("Dolby Vision (dvhe)"));
        equal("HEVC", HudStyle.codecName("video/hevc"));
        equal("AVC", HudStyle.codecName("video/avc"));
        equal("AV1", HudStyle.codecName("video/av01"));
        equal("VP9", HudStyle.codecName("video/x-vnd.on2.vp9"));
        equal(null, HudStyle.codecName("video/dolby-vision"));
        equal(null, HudStyle.codecName(null));
        equal("video/mpeg2", HudStyle.codecName("video/mpeg2"));
        equal(330L, HudStyle.fadeDuration(true, 0f));
        equal(300L, HudStyle.fadeDuration(false, 1f));
        equal(165L, HudStyle.fadeDuration(true, 0.5f));
        equal(150L, HudStyle.fadeDuration(false, 0.5f));
        equal(1L, HudStyle.fadeDuration(true, 1f));
        equal(1L, HudStyle.fadeDuration(false, 0f));
    }

    private static void history() {
        CropState.Snapshot first = snapshot(1, "3840×2160");
        CropState.Snapshot second = snapshot(2, "1920×1080");
        ReceiveRate rate = new ReceiveRate();
        long bytes = 6_000_000_000L;
        rate.sample(first, bytes, 1000);
        equal(null, rate.value(first));
        equal(null, rate.history(first).get(0).mbps);
        // A 1250 ms interval must use the measured interval, even when the tick is delayed.
        rate.sample(first, bytes += 1_250_000, 2250);
        equal("8.00 Mbps", rate.value(first));
        equal(8.0, rate.history(first).get(1).mbps);
        rate.sample(first, bytes, 3250);
        equal("0.00 Mbps", rate.value(first));
        equal("0.00 Mbps", rate.hudValue(first));
        equal(0.0, rate.history(first).get(2).mbps);
        rate.sample(first, -1, 4250);
        equal(true, rate.unavailable(first));
        equal(null, rate.value(first));
        equal(null, rate.history(first).get(3).mbps);
        rate.sample(first, bytes += 1_000_000, 5250);
        equal(false, rate.unavailable(first));
        equal(null, rate.history(first).get(4).mbps);
        rate.sample(first, bytes += 10_000_000, 6250);
        equal("80.00 Mbps", rate.value(first));
        equal(128.0, ReceiveRate.axisMax(rate.history(first)));
        rate.sample(first, 100, 7250); // Counter rollback: gap.
        equal(null, rate.value(first));
        rate.sample(first, 1_000_100, 13250); // >5 seconds: gap.
        equal(null, rate.value(first));
        equal(null, rate.history(first).get(7).mbps);
        equal(0, rate.history(second).size());
        equal(null, rate.value(second));
        rate.sample(second, 1_500_100, 14250);
        equal(1, rate.history(second).size());
        equal(null, rate.value(second));
        rate.sample(second, 1_500_101, 15250);
        equal("0.00 Mbps", rate.value(second));
        equal("<0.01 Mbps", rate.hudValue(second));

        for (int i = 2; i <= 40; i++) {
            rate.sample(second, 1_500_100 + i * 1000L, 14250 + i * 1000L);
        }
        List<ReceiveRate.Point> history = rate.history(second);
        equal(31, history.size());
        equal(30_000L, history.get(30).elapsedMs - history.get(0).elapsedMs);
        equal(32.0, ReceiveRate.axisMax(history));
        rate.sample(second, 1_600_100, 60000); // A long gap also ages out prior samples.
        equal(null, rate.value(second));
        equal(true, rate.history(second).get(0).elapsedMs >= 30000);
        rate.sample(second, 1_700_100, 2000); // Monotonic clock reset.
        equal(1, rate.history(second).size());
        equal(null, rate.value(second));
        rate.sample(snapshot(2, null), 2_000_000, 3000);
        equal(0, rate.history(second).size());
        equal(null, rate.value(second));
    }

    public static void main(String[] args) {
        presentation();
        history();
        System.out.println("HUD V4 geometry, range palette, codec labels, fade timing, and RX history tests passed");
    }
}
