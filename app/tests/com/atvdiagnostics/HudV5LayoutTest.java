package com.atvdiagnostics;

import java.awt.Font;
import java.awt.font.FontRenderContext;
import java.io.File;
import java.util.Locale;

/** Host-side width checks using the local Android Studio layoutlib font files. */
public final class HudV5LayoutTest {
    private static final FontRenderContext CONTEXT = new FontRenderContext(null, true, true);

    private static void fits(Font font, String text, int size, int width) {
        if (font.canDisplayUpTo(text) != -1) throw new AssertionError("Missing glyphs: " + text);
        // Bold at the design size gives a conservative width check for weights 500–650.
        double measured = font.deriveFont(Font.BOLD, (float) size).getStringBounds(text, CONTEXT).getWidth();
        if (measured > width) throw new AssertionError(text + ": " + measured + " > " + width);
        System.out.printf(Locale.US, "%s: %.1f / %d px%n", text, measured, width);
    }

    public static void main(String[] args) throws Exception {
        if (args.length != 2) throw new IllegalArgumentException("Provide Roboto TTF and Noto Sans CJK TTC paths.");
        Font latin = Font.createFont(Font.TRUETYPE_FONT, new File(args[0]));
        Font chinese = null;
        for (Font font : Font.createFonts(new File(args[1]))) {
            if (font.getFontName(Locale.ROOT).contains("CJK SC")) {
                chinese = font;
                break;
            }
        }
        if (chinese == null) throw new AssertionError("Simplified Chinese font missing");

        int contentWidth = HudStyle.WIDTH - 2 * HudStyle.CONTENT_PADDING_X;
        int rightWidth = HudStyle.HERO_RIGHT_MAX;
        int leftWidth = contentWidth - HudStyle.HERO_COLUMN_GAP - rightWidth;
        if (contentWidth != 422 || leftWidth != 212 || HudStyle.HERO_LABEL_SIZE != 15
                || HudStyle.HERO_RESOLUTION_SIZE != 34 || HudStyle.HERO_RANGE_SIZE != 25)
            throw new AssertionError("V5 reference geometry mismatch");

        fits(latin, "Picture resolution", HudStyle.HERO_LABEL_SIZE, leftWidth);
        fits(latin, "Dynamic range", HudStyle.HERO_LABEL_SIZE, rightWidth);
        fits(latin, "3840 × 2160", HudStyle.HERO_RESOLUTION_SIZE, leftWidth);
        fits(latin, "Dolby Vision", HudStyle.HERO_RANGE_SIZE, rightWidth);
        fits(latin, "HDR10+", HudStyle.HERO_RANGE_SIZE, rightWidth);
        fits(latin, "unknown)", HudStyle.HERO_RANGE_SIZE, rightWidth);
        fits(chinese, "画面分辨率", HudStyle.HERO_LABEL_SIZE, leftWidth);
        fits(chinese, "动态范围", HudStyle.HERO_LABEL_SIZE, rightWidth);
        fits(chinese, "杜比视界", HudStyle.HERO_RANGE_SIZE, rightWidth);
        // The long generic HDR label may wrap. Its individual parts still fit.
        fits(chinese, "HDR（", HudStyle.HERO_RANGE_SIZE, rightWidth);
        fits(chinese, "类型未知）", HudStyle.HERO_RANGE_SIZE, rightWidth);
        fits(latin, "CDN · Fastly · Singapore", HudStyle.CDN_TEXT_SIZE, contentWidth);
        fits(latin, "CDN · Akamai · Tokyo", HudStyle.CDN_TEXT_SIZE, contentWidth);
        fits(chinese, "CDN · Apple · 台北", HudStyle.CDN_TEXT_SIZE, contentWidth);
        fits(chinese, "CDN · Fastly · 新加坡", HudStyle.CDN_TEXT_SIZE, contentWidth);
        // Long labels use the native single-line end ellipsis within the same width.
        String longName = "CDN · Akamai · Frankfurt am Main, Hesse, Germany, Frankfurt Metropolitan Region";
        if (latin.deriveFont((float) HudStyle.CDN_TEXT_SIZE).getStringBounds(longName, CONTEXT).getWidth() <= contentWidth)
            throw new AssertionError("Long-place fixture should exercise ellipsis");
        if (HudStyle.CDN_MIN_HEIGHT - HudStyle.MIN_HEIGHT != 24)
            throw new AssertionError("V6 optional row geometry mismatch");
        System.out.println("V5 bilingual header width checks passed");
    }
}
