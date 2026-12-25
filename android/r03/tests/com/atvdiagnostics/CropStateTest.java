package com.atvdiagnostics;

import java.util.Locale;

public final class CropStateTest {
    private static final long START = 1600000000000L;
    private static final int UID = 10042;

    private static String record(long time, int uid, int pid, String tag, String body) {
        return String.format(Locale.US, "    %d.%03d %d %d 200 I %s : %s",
            time / 1000, time % 1000, uid, pid, tag, body);
    }

    private static String format(long time, int uid, int pid, String crop) {
        return record(time, uid, pid, "Luna", "AndroidRender.cpp:425 <W> format changed to: "
            + "mime: string(video/raw), stride: int32(4096), crop: Rect(" + crop + "), "
            + "width: int32(3840), height: int32(2160)}");
    }

    private static void equals(Object expected, Object actual) {
        if (!java.util.Objects.equals(expected, actual)) throw new AssertionError(expected + " != " + actual);
    }

    public static void main(String[] args) {
        CropState state = new CropState(UID, START);
        equals(false, state.accept(format(START - 1, UID, 100, "0, 0, 3839, 2159"), START));
        equals(false, state.accept(format(START + 1, UID + 1, 100, "0, 0, 3839, 2159"), START + 1));
        equals(null, state.snapshot(START + 1).dimensions);
        state.accept(record(START + 2, 1000, 500, "wm_resume_activity", "[0,10,123," + CropState.PACKAGE + "/.MainActivity]"), START + 2);
        String first = format(START + 3, UID, 100, "5, 3, 388, 194");
        equals(true, state.accept(first, START + 3));
        equals("384×192", state.snapshot(START + 3).dimensions);
        equals(false, state.accept(first, START + 100));
        equals("已观察", state.snapshot(START + 3 + 3_600_000).status);
        equals("384×192", state.snapshot(START + 3 + 3_600_000).dimensions);
        equals(true, state.accept(format(START + 4, UID, 100, "0, 0, 3839, 1919"), START + 4));
        equals("3840×1920", state.snapshot(START + 4).dimensions);
        state.accept(format(START + 5, UID, 100, "0, 0, 3840, 2159"), START + 5);
        equals("格式无效", state.snapshot(START + 5).status);
        equals(null, state.snapshot(START + 5).dimensions);
        state.accept(format(START + 6, UID, 100, "0, 0, 3839, 2159"), START + 6);
        equals("3840×2160", state.snapshot(START + 6).dimensions);
        state.accept(record(START + 7, UID, 100, "Luna", "[HlsPlayer] > [0][Playing] Player.stop, reason=EndOfStream"), START + 7);
        equals("播放已停止", state.snapshot(START + 7).status);
        equals(false, state.accept(format(START + 8, UID, 100, "0, 0, 3839, 2159"), START + 8));
        state.accept(record(START + 9, UID, 100, "Luna", "[HlsPlayer] > [0][Idle] Player.play, ..."), START + 9);
        state.accept(format(START + 10, UID, 100, "0, 0, 1023, 575"), START + 10);
        equals("1024×576", state.snapshot(START + 10).dimensions);
        state.accept(record(START + 11, 1000, 500, "wm_pause_activity", "[0,123," + CropState.PACKAGE + "/.MainActivity,userLeaving=true]"), START + 11);
        equals(null, state.snapshot(START + 11).dimensions);
        equals(false, state.accept(format(START + 12, UID, 100, "0, 0, 3839, 2159"), START + 12));
        state.accept(record(START + 13, 1000, 500, "wm_resume_activity", "[0,10,123," + CropState.PACKAGE + "/.MainActivity]"), START + 13);
        state.accept(format(START + 14, UID, 100, "0, 0, 3839, 2159"), START + 14);
        state.accept(record(START + 15, 1000, 500, "am_proc_died", "[0,100," + CropState.PACKAGE + ",900,19]"), START + 15);
        equals(null, state.snapshot(START + 15).dimensions);
        state.accept(format(START + 16, UID, 101, "0, 0, 507, 253"), START + 16);
        equals("508×254", state.snapshot(START + 16).dimensions);
        state.disconnected(START + 17);
        equals("日志采集中断", state.snapshot(START + 17).status);
        equals(null, state.snapshot(START + 17).dimensions);
        testPlaybackMetrics();
        testDolbyVisionHistory();
        testMidPlaybackStartupRecovery();
        System.out.println("CropState, receive rate and startup recovery tests passed");
    }

    private static void testPlaybackMetrics() {
        CropState state = new CropState(UID, START,
            java.util.Collections.singletonMap("OMX.test.video.decoder", "video/hevc"));
        state.accept(record(START + 1, UID, 100, "Luna", "[HlsPlayer] Player.play,"), START + 1);
        String surface = "[OMX.dolby.vision.dvhe.stn.decoder.secure] setting surface generation to 101";
        equals(false, state.accept(record(START + 2, UID + 1, 100, "MediaCodec", surface), START + 2));
        equals(false, state.accept(record(START + 2, UID, 101, "MediaCodec", surface), START + 2));
        equals(true, state.accept(record(START + 2, UID, 100, "MediaCodec", surface), START + 2));
        equals(null, state.snapshot(START + 2).decoderType);
        equals(null, state.snapshot(START + 2).dynamicRange);
        String audio = "AndroidRender.cpp:425 <W> format changed to: channel-count: int32(2), "
            + "mime: string(audio/raw), pcm-encoding: int32(2), sample-rate: int32(48000)}";
        state.accept(record(START + 3, UID, 100, "Luna", audio), START + 3);
        String video = format(START + 4, UID, 100, "0, 0, 3839, 2159");
        state.accept(video.replace("mime:", "color-transfer: int32(3), frame-rate: float(23.976), mime:"), START + 4);
        CropState.Snapshot snap = state.snapshot(START + 4 + 3_600_000);
        equals("3840×2160", snap.dimensions);
        equals("SDR", snap.transfer);
        equals(3, snap.transferCode);
        equals("Dolby Vision（解码器识别）", snap.dynamicRange);
        equals("Dolby Vision (dvhe)", snap.decoderType);
        equals("23.976 fps", snap.frameRate);
        equals("PCM · 2ch · 48000 Hz", snap.audioOutput);
        equals("已观察", snap.status);
        equals(START + 4, snap.observed);

        ReceiveRate rate = new ReceiveRate();
        rate.sample(snap, 1000, 1000);
        equals(null, rate.value(snap));
        rate.sample(snap, 1001000, 2000);
        equals("8.00 Mbps", rate.value(snap));
        rate.sample(snap, 1001000, 3000);
        equals("0.00 Mbps", rate.value(snap));
        rate.sample(snap, 100, 4000);
        equals(null, rate.value(snap));
        rate.sample(snap, 100100, 10000);
        equals(null, rate.value(snap));
        rate.sample(snap, 1100100, 11000);
        equals("8.00 Mbps", rate.value(snap));

        state.accept(format(START + 5, UID, 100, "0, 0, 1023, 575")
            .replace("mime:", "color-transfer: int32(6), mime:"), START + 5);
        snap = state.snapshot(START + 5);
        equals("PQ (HDR)", snap.transfer);
        equals("Dolby Vision（解码器识别）", snap.dynamicRange);
        equals(null, snap.frameRate);
        equals("PCM · 2ch · 48000 Hz", snap.audioOutput);
        state.accept(format(START + 6, UID, 100, "0, 0, 1023, 575")
            .replace("mime:", "color-transfer: int32(7), mime:"), START + 6);
        equals("HLG (HDR)", state.snapshot(START + 6).transfer);
        equals("Dolby Vision（解码器识别）", state.snapshot(START + 6).dynamicRange);
        state.accept(record(START + 7, UID, 100, "MediaCodec",
            "[OMX.test.video.decoder] setting surface generation to 102"), START + 7);
        equals(null, state.snapshot(START + 7).decoderType);
        equals(null, state.snapshot(START + 7).dimensions);
        equals(null, state.snapshot(START + 7).dynamicRange);
        equals(null, state.snapshot(START + 7).transferCode);
        state.accept(format(START + 8, UID, 100, "0, 0, 1023, 575"), START + 8);
        equals("video/hevc", state.snapshot(START + 8).decoderType);
        equals(null, state.snapshot(START + 8).transfer);
        equals(null, state.snapshot(START + 8).dynamicRange);

        state.accept(record(START + 9, UID, 100, "Luna", "[HlsPlayer] Player.play,"), START + 9);
        snap = state.snapshot(START + 9);
        equals(null, snap.dimensions);
        equals(null, snap.decoderType);
        equals(null, snap.dynamicRange);
        equals(null, snap.transferCode);
        equals(null, snap.audioOutput);
        equals(null, snap.frameRate);
        equals(null, rate.value(snap));
        state.accept(format(START + 10, UID, 100, "0, 0, 1023, 575"), START + 10);
        rate.sample(state.snapshot(START + 10), 2000100, 12000);
        equals(null, rate.value(state.snapshot(START + 10)));
        state.accept(record(START + 11, UID, 100, "Luna", audio), START + 11);
        state.accept(record(START + 12, UID, 100, "Luna", "[HlsPlayer] Player.stop,"), START + 12);
        equals(null, state.snapshot(START + 12).audioOutput);
        equals(false, state.accept(record(START + 13, UID, 100, "MediaCodec", surface), START + 13));
        equals(false, state.accept(record(START + 14, UID, 100, "Luna", audio), START + 14));
    }

    private static String video(long time, int pid, String crop, int transfer) {
        return format(time, UID, pid, crop).replace("mime:", "color-transfer: int32(" + transfer + "), mime:");
    }

    private static void testDolbyVisionHistory() {
        // Synthetic secure and non-secure decoder bindings across two playback contexts.
        long start = START + 100_000L;
        int pid = 200;
        java.util.Map<String, String> decoders = new java.util.HashMap<>();
        decoders.put("OMX.dolby.vision.dvhe.stn.decoder", "video/dolby-vision");
        decoders.put("OMX.test.video.decoder", "video/hevc");
        CropState state = new CropState(UID, start, decoders);
        state.accept(record(start, UID, pid, "Luna", "[HlsPlayer] Player.play,"), start);
        long secureTime = start + 1000;
        state.accept(record(secureTime, UID, pid, "MediaCodec",
            "[OMX.dolby.vision.dvhe.stn.decoder.secure] setting surface generation to 103"), secureTime);
        equals(null, state.snapshot(secureTime).dynamicRange);
        long rawTime = start + 1100;
        state.accept(video(rawTime, pid, "0, 0, 1023, 575", 3), rawTime);
        equals("Dolby Vision（解码器识别）", state.snapshot(rawTime).dynamicRange);
        equals(3, state.snapshot(rawTime).transferCode);
        equals("SDR", state.snapshot(rawTime).transfer);
        long fullTime = start + 12000;
        state.accept(video(fullTime, pid, "0, 0, 3839, 2159", 3), fullTime);
        equals("3840×2160", state.snapshot(fullTime).dimensions);
        equals("Dolby Vision（解码器识别）", state.snapshot(fullTime + 74000).dynamicRange);
        long stopTime = start + 40000;
        state.accept(record(stopTime, UID, pid, "Luna", "[HlsPlayer] Player.stop,"), stopTime);
        equals(null, state.snapshot(stopTime).dynamicRange);
        equals(null, state.snapshot(stopTime).transferCode);

        long playTime = start + 50000;
        state.accept(record(playTime, UID, pid, "Luna", "[HlsPlayer] Player.play,"), playTime);
        long bindTime = playTime + 1000;
        state.accept(record(bindTime, UID, pid, "MediaCodec",
            "[OMX.dolby.vision.dvhe.stn.decoder] setting surface generation to 104"), bindTime);
        equals(null, state.snapshot(bindTime).dynamicRange);
        long decodedTime = playTime + 1100;
        state.accept(video(decodedTime, pid, "0, 0, 1023, 575", 3), decodedTime);
        equals("video/dolby-vision", state.snapshot(decodedTime).decoderType);
        equals("Dolby Vision（解码器识别）", state.snapshot(decodedTime).dynamicRange);
        equals(3, state.snapshot(decodedTime).transferCode);

        long change = playTime + 2000;
        state.accept(record(change, UID, pid, "MediaCodec", "[OMX.test.video.decoder] setting surface generation to 105"), change);
        equals(null, state.snapshot(change).dynamicRange);
        equals(null, state.snapshot(change).transferCode);
        state.accept(video(change + 1, pid, "0, 0, 1023, 575", 3), change + 1);
        equals("SDR", state.snapshot(change + 1).dynamicRange);
        state.accept(video(change + 2, pid, "0, 0, 1023, 575", 6), change + 2);
        equals("PQ (HDR)", state.snapshot(change + 2).dynamicRange);
        state.accept(video(change + 3, pid, "0, 0, 1023, 575", 7), change + 3);
        equals("HLG (HDR)", state.snapshot(change + 3).dynamicRange);
        state.accept(video(change + 4, pid, "0, 0, 1023, 575", 0), change + 4);
        equals(null, state.snapshot(change + 4).dynamicRange);
        equals(0, state.snapshot(change + 4).transferCode);
        state.accept(record(change + 5, UID, pid, "Luna", "[HlsPlayer] Player.stop,"), change + 5);
        equals(null, state.snapshot(change + 5).transferCode);
    }

    private static void testMidPlaybackStartupRecovery() {
        // Synthetic playback emits its only secure decoder binding before service startup.
        long start = START + 300_000L;
        int pid = 200;
        long playTime = start - 6000, bindTime = start - 1500, audioTime = start - 1400;
        long initialTime = start - 1200, laterTime = start + 2000, fullTime = start + 5000;
        long stopTime = start + 40000;
        String play = record(playTime, UID, pid, "Luna", "[HlsPlayer] Player.play,");
        String secure = record(bindTime, UID, pid, "MediaCodec",
            "[OMX.dolby.vision.dvhe.stn.decoder.secure] setting surface generation to 106");
        String audio = record(audioTime, UID, pid, "Luna", "AndroidRender.cpp:425 <W> format changed to: "
            + "channel-count: int32(2), mime: string(audio/raw), pcm-encoding: int32(2), sample-rate: int32(48000)}");
        String initial = video(initialTime, pid, "0, 0, 1083, 541", 3);
        String later = video(laterTime, pid, "0, 0, 1919, 959", 3);
        String full = video(fullTime, pid, "0, 0, 3839, 1919", 3);
        String stop = record(stopTime, UID, pid, "Luna", "[HlsPlayer] Player.stop,");
        java.util.Map<String, String> decoders = java.util.Collections.singletonMap("OMX.test.video.decoder", "video/hevc");

        CropState liveOnly = new CropState(UID, start, decoders);
        equals(false, liveOnly.accept(secure, start));
        liveOnly.accept(later, laterTime);
        equals("1920×960", liveOnly.snapshot(laterTime).dimensions);
        equals("SDR", liveOnly.snapshot(laterTime).transfer);
        equals(null, liveOnly.snapshot(laterTime).dynamicRange);

        CropState history = new CropState(UID, 0, decoders);
        for (String line : new String[] {play, secure, audio, initial}) history.acceptHistory(line, start);
        equals(false, history.acceptHistory(later, start));
        equals(true, history.resumeHistoryAt(start));
        equals("1084×542", history.snapshot(start).dimensions);
        equals("PCM · 2ch · 48000 Hz", history.snapshot(start).audioOutput);
        equals("Dolby Vision（解码器识别）", history.snapshot(start).dynamicRange);
        equals(false, history.accept(initial, start));
        history.accept(later, laterTime);
        history.accept(full, fullTime);
        equals("3840×1920", history.snapshot(fullTime).dimensions);
        equals("SDR", history.snapshot(fullTime).transfer);
        equals("Dolby Vision（解码器识别）", history.snapshot(fullTime).dynamicRange);
        history.accept(stop, stopTime);
        equals(null, history.snapshot(stopTime).dynamicRange);

        // The same old decoder must not be recovered once the session has ended.
        for (String boundary : new String[] {
            stop,
            record(start + 1, 1000, 500, "wm_pause_activity", "[0,123," + CropState.PACKAGE + "/.MainActivity]"),
            record(start + 1, 1000, 500, "am_proc_died", "[0," + pid + "," + CropState.PACKAGE + ",900,19]"),
            record(start + 1, UID, pid, "Luna", "[HlsPlayer] Player.play,")
        }) {
            long nextStart = stopTime + 1000;
            CropState ended = new CropState(UID, 0, decoders);
            for (String line : new String[] {play, secure, audio, initial, boundary}) ended.acceptHistory(line, nextStart);
            equals(false, ended.resumeHistoryAt(nextStart));
        }

        CropState noPlay = new CropState(UID, 0, decoders);
        noPlay.acceptHistory(format(bindTime - 100, UID, pid, "0, 0, 1023, 575"), start);
        noPlay.acceptHistory(secure, start);
        noPlay.acceptHistory(initial, start);
        equals("Dolby Vision（解码器识别）", noPlay.snapshot(start).dynamicRange);
        equals(false, noPlay.resumeHistoryAt(start));

        // A subsequent observed SDR playback remains SDR, including a cold service start.
        long nextStart = stopTime + 2000;
        CropState sdr = new CropState(UID, 0, decoders);
        for (String line : new String[] {play, secure, initial, stop}) sdr.acceptHistory(line, nextStart);
        sdr.acceptHistory(record(nextStart - 3, UID, pid, "Luna", "[HlsPlayer] Player.play,"), nextStart);
        sdr.acceptHistory(record(nextStart - 2, UID, pid, "MediaCodec",
            "[OMX.test.video.decoder] setting surface generation to 107"), nextStart);
        sdr.acceptHistory(video(nextStart - 1, pid, "0, 0, 1023, 575", 3), nextStart);
        equals(true, sdr.resumeHistoryAt(nextStart));
        equals("SDR", sdr.snapshot(nextStart).dynamicRange);
        equals("video/hevc", sdr.snapshot(nextStart).decoderType);
    }
}
