package com.atvdiagnostics;


/** HUD design dimensions are measured against the 1920 × 1080 reference canvas. */
final class HudStyle {
    static final int WIDTH = 460;
    static final int MIN_HEIGHT = 240;
    static final int CDN_TOP_MARGIN = 8;
    static final int CDN_LINE_HEIGHT = 16;
    static final int CDN_TEXT_SIZE = 12;
    static final int CDN_MIN_HEIGHT = MIN_HEIGHT + CDN_TOP_MARGIN + CDN_LINE_HEIGHT;
    static final int RIGHT = 80;
    static final int TOP = 40;
    static final int CORNER = 26;
    // Content padding includes the 1 px outer border of the V5 reference.
    static final int CONTENT_PADDING_X = 19;
    static final int CONTENT_PADDING_TOP = 16;
    static final int CONTENT_PADDING_BOTTOM = 15;
    static final int HERO_LABEL_SIZE = 15;
    static final int HERO_RESOLUTION_SIZE = 34;
    static final int HERO_RANGE_SIZE = 25;
    static final int HERO_LABEL_HEIGHT = 20;
    static final int HERO_VALUE_HEIGHT = 39;
    static final int HERO_ROW_GAP = 3;
    static final int HERO_COLUMN_GAP = 16;
    // A long range value may wrap while reserving room for the resolution.
    static final int HERO_RIGHT_MAX = 194;
    static final int FADE_IN_MS = 330;
    static final int FADE_OUT_MS = 300;

    static float designDp(float widthDp, float heightDp) {
        return Math.min(widthDp / 1920f, heightDp / 1080f);
    }

    static long fadeDuration(boolean visible, float currentAlpha) {
        float remaining = visible ? 1f - currentAlpha : currentAlpha;
        return Math.max(1, Math.round((visible ? FADE_IN_MS : FADE_OUT_MS) * remaining));
    }

    /** Present existing decoder evidence as a codec name, preserving raw evidence in logs. */
    static String codecName(String decoder) {
        if (decoder == null) return null;
        switch (decoder) {
            case "video/hevc":
            case "Dolby Vision (dvhe)": return "HEVC";
            case "video/avc": return "AVC";
            case "video/av01": return "AV1";
            case "video/x-vnd.on2.vp9": return "VP9";
            // The generic Dolby Vision MIME identifies range, not the base codec.
            case "video/dolby-vision": return null;
            default: return decoder;
        }
    }

    enum Range {
        DOLBY_VISION(R.string.hud_dolby_vision, 0xFFEEE6FF),
        HDR10(R.string.hud_hdr10, 0xFFD8EDFF),
        HDR10_PLUS(R.string.hud_hdr10_plus, 0xFFC9F4EF),
        HLG(R.string.hud_hlg, 0xFFFFE7BA),
        SDR(R.string.hud_sdr, 0xFFF1F3F5),
        HDR_UNKNOWN(R.string.hud_hdr_unknown, 0xFFD8DCE0),
        UNKNOWN(R.string.hud_unknown, 0xFFD8DCE0);

        final int label, foreground;

        Range(int label, int foreground) {
            this.label = label;
            this.foreground = foreground;
        }

        // Translate already classified evidence. PQ alone has no confirmed HDR subtype.
        static Range of(String observed) {
            if (observed == null) return UNKNOWN;
            switch (observed) {
                case "Dolby Vision（解码器识别）":
                case "Dolby Vision": return DOLBY_VISION;
                case "HDR10": return HDR10;
                case "HDR10+": return HDR10_PLUS;
                case "HLG (HDR)":
                case "HLG": return HLG;
                case "SDR": return SDR;
                case "PQ (HDR)":
                case "HDR": return HDR_UNKNOWN;
                default: return UNKNOWN;
            }
        }
    }
}
