package com.atvdiagnostics;

import java.util.Collections;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Last observed decoder formats for one Apple TV playback context. */
final class CropState {
    static final String PACKAGE = "com.apple.atve.androidtv.appletv";
    private static final String DV_MIME = "video/dolby-vision";
    private static final String DVHE_DECODER = "Dolby Vision (dvhe)";
    private static final Pattern HEADER = Pattern.compile(
        "^\\s*(\\d{9,}\\.\\d+)\\s+(\\d+)\\s+(\\d+)\\s+(\\d+)\\s+[VDIWEFA]\\s+([^:]+):\\s*(.*)$");
    private static final Pattern FORMAT = Pattern.compile("AndroidRender\\.cpp:425\\s+<\\w>\\s+format changed to:");
    private static final Pattern VIDEO = Pattern.compile("\\bmime:\\s*string\\(video/raw\\)");
    private static final Pattern AUDIO = Pattern.compile("\\bmime:\\s*string\\(audio/raw\\)");
    private static final Pattern WIDTH = intField("width");
    private static final Pattern HEIGHT = intField("height");
    private static final Pattern TRANSFER = intField("color-transfer");
    private static final Pattern CHANNELS = intField("channel-count");
    private static final Pattern SAMPLE_RATE = intField("sample-rate");
    private static final Pattern FRAME_RATE = Pattern.compile("(?:^|[,{\\s])frame-rate:\\s*(?:int32|float|double)\\((\\d+(?:\\.\\d+)?)\\)");
    private static final Pattern RECT = Pattern.compile("\\bcrop:\\s*Rect\\(\\s*(-?\\d+)\\s*,\\s*(-?\\d+)\\s*,\\s*(-?\\d+)\\s*,\\s*(-?\\d+)\\s*\\)");
    private static final Pattern SURFACE = Pattern.compile("^\\[([A-Za-z0-9._-]+)\\] setting surface generation to \\d+$");

    private final int targetUid;
    private final long startTime;
    private final Map<String, String> decoderTypes;
    private long lastContextTime;
    private long lastVideoTime;
    private long lastAudioTime;
    private long lastDecoderTime;
    private String lastVideoKey;
    private String lastAudioKey;
    private int pid = -1;
    private Boolean foreground;
    private boolean stopped;
    private boolean playbackStarted;
    private long session;
    private String dimensions;
    private Integer bufferWidth, bufferHeight, audioChannels, audioSampleRate;
    private String eventKind = "initial";
    private long eventTime;
    private Integer transferCode;
    private String frameRate;
    private String decoderName;
    private String decoderType;
    private String audioOutput;
    private long observed;
    private String reason = "等待新格式";

    CropState(int targetUid, long startTime) {
        this(targetUid, startTime, Collections.emptyMap());
    }

    CropState(int targetUid, long startTime, Map<String, String> decoderTypes) {
        this.targetUid = targetUid;
        this.startTime = startTime;
        this.decoderTypes = decoderTypes;
        this.lastContextTime = startTime;
    }

    /** Return true when a display observation or its validity changes. */
    synchronized boolean accept(String line, long now) {
        return accept(line, now, Long.MAX_VALUE);
    }

    synchronized int playbackPid() { return pid; }

    // Replay only records that precede the live collector's start boundary.
    synchronized boolean acceptHistory(String line, long liveStartTime) {
        return accept(line, liveStartTime, liveStartTime);
    }

    // A historical decoder belongs to the current context only if its play boundary
    // is present and no subsequent stop, process exit or foreground change invalidated it.
    synchronized boolean resumeHistoryAt(long liveStartTime) {
        if (!playbackStarted || stopped || Boolean.FALSE.equals(foreground) || decoderName == null) return false;
        lastContextTime = Math.max(lastContextTime, liveStartTime);
        return true;
    }

    private boolean accept(String line, long now, long exclusiveEndTime) {
        Matcher header = HEADER.matcher(line);
        if (!header.matches()) return false;
        long eventTime = Math.round(Double.parseDouble(header.group(1)) * 1000);
        if (eventTime < startTime || eventTime < lastContextTime || eventTime > now + 1000
                || eventTime >= exclusiveEndTime) return false;
        int uid = Integer.parseInt(header.group(2));
        int eventPid = Integer.parseInt(header.group(3));
        String tag = header.group(5).trim();
        String message = header.group(6);

        if (uid == 1000) {
            if (tag.equals("wm_set_resumed_activity") || tag.equals("wm_resume_activity")) {
                boolean next = message.contains("," + PACKAGE + "/");
                if (!Boolean.valueOf(next).equals(foreground)) {
                    foreground = next;
                    invalidate(next ? "等待新格式" : "Apple TV 已离开前台", eventTime);
                    return changed(next ? "foreground" : "background", eventTime);
                }
            } else if ((tag.equals("wm_pause_activity") || tag.equals("wm_stop_activity") || tag.equals("wm_finish_activity"))
                    && message.contains("," + PACKAGE + "/")) {
                foreground = false;
                invalidate("Apple TV 已离开前台", eventTime);
                return changed("background", eventTime);
            } else if ((tag.equals("am_proc_died") || tag.equals("am_kill"))
                    && message.contains("," + PACKAGE + ",")) {
                pid = -1;
                stopped = false;
                invalidate("Apple TV 进程退出", eventTime);
                return changed("process_exit", eventTime);
            }
        }
        if (uid != targetUid) return false;
        if (tag.equals("MediaCodec")) {
            // Only accept surface-bound decoder records from the current Luna process.
            if (pid != eventPid || stopped || Boolean.FALSE.equals(foreground) || eventTime < lastDecoderTime) return false;
            Matcher surface = SURFACE.matcher(message);
            if (!surface.matches()) return false;
            String name = surface.group(1);
            String type = decoderTypes.get(name);
            // This component identifies the decoder binding before video output.
            if (name.equals("OMX.dolby.vision.dvhe.stn.decoder.secure")) type = DVHE_DECODER;
            lastDecoderTime = eventTime;
            if (name.equals(decoderName)) return false;
            decoderName = name;
            decoderType = type;
            // A different surface-bound codec needs a new video output observation.
            clearVideo("等待新解码格式");
            return changed("decoder", eventTime);
        }
        if (!tag.equals("Luna")) return false;
        boolean play = message.contains("[HlsPlayer]") && message.contains("Player.play,");
        boolean stop = message.contains("[HlsPlayer]") && message.contains("Player.stop,");
        Matcher marker = FORMAT.matcher(message);
        String format = marker.find() ? message.substring(marker.end()) : null;
        boolean video = format != null && VIDEO.matcher(format).find();
        boolean audio = format != null && AUDIO.matcher(format).find();
        if (!play && !stop && !video && !audio) return false;

        if (pid != eventPid) {
            pid = eventPid;
            stopped = false;
            invalidate("等待新进程格式", eventTime);
        }
        if (stop) {
            stopped = true;
            invalidate("播放已停止", eventTime);
            return changed("play_stop", eventTime);
        }
        if (play) {
            stopped = false;
            invalidate("等待新播放格式", eventTime);
            playbackStarted = true;
            return changed("play_start", eventTime);
        }
        if (Boolean.FALSE.equals(foreground) || stopped) return false;
        String eventKey = header.group(3) + ":" + header.group(4) + ":" + format;
        if (audio) {
            if (eventTime < lastAudioTime || (eventTime == lastAudioTime && eventKey.equals(lastAudioKey))) return false;
            lastAudioTime = eventTime;
            lastAudioKey = eventKey;
            Integer channels = positiveInt(CHANNELS, format);
            Integer sampleRate = positiveInt(SAMPLE_RATE, format);
            audioChannels = channels;
            audioSampleRate = sampleRate;
            audioOutput = "PCM · " + (channels == null ? "—" : channels + "ch")
                + " · " + (sampleRate == null ? "—" : sampleRate + " Hz");
            return changed("audio_format", eventTime);
        }
        // Resolve equal millisecond timestamps using the complete format record, PID and TID.
        if (eventTime < lastVideoTime || eventTime < lastDecoderTime
                || (eventTime == lastVideoTime && eventKey.equals(lastVideoKey))) return false;
        lastVideoTime = eventTime;
        lastVideoKey = eventKey;
        String crop = parseCrop(format);
        if (crop == null) {
            clearVideo("格式无效");
            bufferWidth = positiveInt(WIDTH, format);
            bufferHeight = positiveInt(HEIGHT, format);
            return changed("invalid_video_format", eventTime);
        }
        dimensions = crop;
        bufferWidth = positiveInt(WIDTH, format);
        bufferHeight = positiveInt(HEIGHT, format);
        transferCode = integerField(TRANSFER, format);
        frameRate = parseFrameRate(format);
        observed = eventTime;
        reason = "已观察";
        return changed("video_format", eventTime);
    }

    private boolean changed(String kind, long time) {
        eventKind = kind;
        eventTime = time;
        return true;
    }

    static String parseCrop(String format) {
        Matcher width = WIDTH.matcher(format);
        Matcher height = HEIGHT.matcher(format);
        Matcher crop = RECT.matcher(format);
        if (!width.find() || !height.find() || !crop.find()) return null;
        try {
            int w = Integer.parseInt(width.group(1));
            int h = Integer.parseInt(height.group(1));
            int left = Integer.parseInt(crop.group(1));
            int top = Integer.parseInt(crop.group(2));
            int right = Integer.parseInt(crop.group(3));
            int bottom = Integer.parseInt(crop.group(4));
            if (left < 0 || top < 0 || right < left || bottom < top || right >= w || bottom >= h) return null;
            return (right - left + 1) + "×" + (bottom - top + 1);
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private static Pattern intField(String key) {
        return Pattern.compile("(?:^|[,{\\s])" + key + ":\\s*int32\\((\\d+)\\)");
    }

    private static Integer integerField(Pattern pattern, String format) {
        Matcher matcher = pattern.matcher(format);
        if (!matcher.find()) return null;
        try {
            return Integer.parseInt(matcher.group(1));
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private static Integer positiveInt(Pattern pattern, String format) {
        Integer value = integerField(pattern, format);
        return value != null && value > 0 ? value : null;
    }

    // Android MediaFormat.COLOR_TRANSFER_* values; PQ alone cannot identify HDR10 or DV.
    private static String transferLabel(Integer value) {
        if (value == null) return null;
        switch (value) {
            case 3: return "SDR";
            case 6: return "PQ (HDR)";
            case 7: return "HLG (HDR)";
            default: return null;
        }
    }

    private static String dynamicRange(String decoder, String transfer) {
        if (DVHE_DECODER.equals(decoder) || DV_MIME.equalsIgnoreCase(decoder)) {
            return "Dolby Vision（解码器识别）";
        }
        return transfer;
    }

    private static String parseFrameRate(String format) {
        Matcher matcher = FRAME_RATE.matcher(format);
        if (!matcher.find()) return null;
        double rate = Double.parseDouble(matcher.group(1));
        if (!Double.isFinite(rate) || rate <= 0) return null;
        return String.format(Locale.US, "%.3f", rate).replaceAll("0+$", "").replaceAll("\\.$", "") + " fps";
    }

    private void clearVideo(String why) {
        dimensions = null;
        bufferWidth = bufferHeight = null;
        transferCode = null;
        frameRate = null;
        observed = 0;
        reason = why;
    }

    private void invalidate(String why, long time) {
        clearVideo(why);
        playbackStarted = false;
        decoderName = null;
        decoderType = null;
        audioOutput = null;
        audioChannels = audioSampleRate = null;
        lastVideoTime = lastAudioTime = lastDecoderTime = 0;
        lastVideoKey = lastAudioKey = null;
        lastContextTime = time;
        session++;
    }

    synchronized void disconnected(long now) {
        invalidate("日志采集中断", now);
        changed("collector_disconnected", now);
    }

    synchronized Snapshot snapshot(long now) {
        // Non-periodic format callbacks remain valid for the observed playback context.
        String confirmedDecoder = dimensions == null ? null : decoderType;
        String transfer = transferLabel(transferCode);
        // On a mid-playback cold start, transfer=3 alone cannot distinguish SDR from
        // a missing Dolby Vision decoder event. Keep the raw observation in diagnostics.
        String range = confirmedDecoder == null && !playbackStarted && "SDR".equals(transfer)
            ? null : dynamicRange(confirmedDecoder, transfer);
        String playback = "unknown";
        if ("日志采集中断".equals(reason)) playback = "collector_disconnected";
        else if (stopped) playback = "stopped";
        else if (Boolean.FALSE.equals(foreground)) playback = "background";
        else if (playbackStarted) playback = "play_start_observed";
        else if (dimensions != null || audioOutput != null) playback = "format_observed";
        return new Snapshot(dimensions, range, transferCode,
            transfer, frameRate, confirmedDecoder, audioOutput, observed, reason, session,
            bufferWidth, bufferHeight, audioChannels, audioSampleRate, decoderName,
            lastAudioTime, lastDecoderTime, eventKind, eventTime, playback);
    }

    static final class Snapshot {
        final String dimensions;
        final String dynamicRange;
        final Integer transferCode;
        final String transfer;
        final String frameRate;
        final String decoderType;
        final String audioOutput;
        final long observed;
        final String status;
        final long session;
        final Integer bufferWidth, bufferHeight, audioChannels, audioSampleRate;
        final String decoderName, eventKind, playback;
        final long audioObserved, decoderObserved, eventTime;
        Snapshot(String dimensions, String dynamicRange, Integer transferCode, String transfer, String frameRate, String decoderType,
                String audioOutput, long observed, String status, long session,
                Integer bufferWidth, Integer bufferHeight, Integer audioChannels, Integer audioSampleRate,
                String decoderName, long audioObserved, long decoderObserved, String eventKind, long eventTime,
                String playback) {
            this.dimensions = dimensions;
            this.dynamicRange = dynamicRange;
            this.transferCode = transferCode;
            this.transfer = transfer;
            this.frameRate = frameRate;
            this.decoderType = decoderType;
            this.audioOutput = audioOutput;
            this.observed = observed;
            this.status = status;
            this.session = session;
            this.bufferWidth = bufferWidth;
            this.bufferHeight = bufferHeight;
            this.audioChannels = audioChannels;
            this.audioSampleRate = audioSampleRate;
            this.decoderName = decoderName;
            this.audioObserved = audioObserved;
            this.decoderObserved = decoderObserved;
            this.eventKind = eventKind;
            this.eventTime = eventTime;
            this.playback = playback;
        }
    }
}
