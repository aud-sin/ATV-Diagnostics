package com.atvdiagnostics;

import android.content.Context;
import android.graphics.Rect;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.LocaleList;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.style.ForegroundColorSpan;
import android.text.style.RelativeSizeSpan;
import android.text.style.TypefaceSpan;
import android.util.DisplayMetrics;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;


import java.util.HashMap;
import java.util.Map;

// Native views, with only locally observed playback metrics.
final class PlaybackHud extends LinearLayout {
    private static final int PRIMARY = 0xFFFFFFFF;
    private static final int SECONDARY = 0xFFD4D8DE;
    private static final int METRIC_VALUE = 0xFFF5F6F8;
    private static final int UNIT = 0xFFE2E6EA;
    private static final int CAPTION = 0xFFE0E5E8;
    private final float designDp;
    private final float density;
    private final TextView dimensions, range, codec, fps, audio, networkLabel, networkValue, graphEmpty;
    private final DownloadGraph graph;
    private final TextView cdnLine;
    private final Map<TextView, Integer> localizedLabels = new HashMap<>();
    private Context localized;
    private LocaleList locales;
    private HudStyle.Range shownRange;

    PlaybackHud(Context context, Rect screen) {
        super(context);
        localized = AppLanguage.localized(context);
        locales = AppLanguage.locales(context);
        DisplayMetrics metrics = getResources().getDisplayMetrics();
        density = metrics.density;
        designDp = HudStyle.designDp(screen.width() / density, screen.height() / density);
        setOrientation(VERTICAL);
        setLayoutDirection(LAYOUT_DIRECTION_LTR);
        setMinimumHeight(px(HudStyle.MIN_HEIGHT));

        // V4's unblurred silver-gray fallback. The slightly stronger neutral backing
        // accounts for the separate 0.8 window alpha over bright video.
        GradientDrawable glass = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
            new int[] {0xEA71757A, 0xEA64686D, 0xEA41464C});
        glass.setColors(new int[] {0xEA71757A, 0xEA64686D, 0xEA41464C}, new float[] {0f, 0.035f, 1f});
        glass.setCornerRadius(px(HudStyle.CORNER));
        glass.setStroke(px(1), 0x4DFFFFFF);
        setBackground(glass);
        setPadding(px(HudStyle.CONTENT_PADDING_X), px(HudStyle.CONTENT_PADDING_TOP),
            px(HudStyle.CONTENT_PADDING_X), px(HudStyle.CONTENT_PADDING_BOTTOM));
        setElevation(px(5));
        setOutlineAmbientShadowColor(0x26000000);
        setOutlineSpotShadowColor(0x26000000);

        TextView resolutionLabel = text(HudStyle.HERO_LABEL_SIZE, SECONDARY, 500);
        label(resolutionLabel, R.string.hud_resolution_label);
        TextView rangeLabel = text(HudStyle.HERO_LABEL_SIZE, SECONDARY, 500);
        label(rangeLabel, R.string.hud_range_label);
        heroRow(resolutionLabel, rangeLabel, HudStyle.HERO_LABEL_HEIGHT, 0);

        dimensions = text(HudStyle.HERO_RESOLUTION_SIZE, PRIMARY, 650);
        dimensions.setLetterSpacing(-0.8f / HudStyle.HERO_RESOLUTION_SIZE);
        range = text(HudStyle.HERO_RANGE_SIZE, PRIMARY, 650);
        range.setLetterSpacing(-0.3f / HudStyle.HERO_RANGE_SIZE);
        range.setBackground(null);
        range.setPadding(0, 0, 0, 0);
        heroRow(dimensions, range, HudStyle.HERO_VALUE_HEIGHT, HudStyle.HERO_ROW_GAP);
        rule(11);

        codec = metric(R.string.hud_codec);
        fps = metric(R.string.hud_fps);
        audio = metric(R.string.hud_audio);
        rule(10);

        LinearLayout network = row(9);
        network.setGravity(Gravity.BOTTOM);
        LinearLayout live = column();
        network.addView(live, new LayoutParams(0, LayoutParams.WRAP_CONTENT, 1));
        networkLabel = text(15, SECONDARY, 400);
        lineHeight(networkLabel, 18.75f);
        networkLabel.setMinimumHeight(px(18.75f));
        live.addView(networkLabel, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));
        networkValue = text(28, PRIMARY, 650);
        networkValue.setMinimumHeight(px(32.2f));
        networkValue.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        LayoutParams valueParams = new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
        valueParams.topMargin = px(4);
        live.addView(networkValue, valueParams);

        LinearLayout graphColumn = column();
        LayoutParams graphParams = new LayoutParams(px(162), LayoutParams.WRAP_CONTENT);
        graphParams.leftMargin = px(12);
        network.addView(graphColumn, graphParams);
        FrameLayout plot = new FrameLayout(context);
        graphColumn.addView(plot, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));
        graph = new DownloadGraph(context, Math.max(1f, px(1.5f)));
        plot.addView(graph, new FrameLayout.LayoutParams(LayoutParams.MATCH_PARENT, px(38), Gravity.CENTER));
        graphEmpty = text(12, SECONDARY, 400);
        graphEmpty.setGravity(Gravity.CENTER);
        plot.addView(graphEmpty, new FrameLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT, Gravity.CENTER));
        TextView caption = text(12, CAPTION, 400);
        caption.setGravity(Gravity.END);
        label(caption, R.string.hud_graph_caption);
        LayoutParams captionParams = new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
        captionParams.topMargin = px(3);
        graphColumn.addView(caption, captionParams);
        cdnLine = text(HudStyle.CDN_TEXT_SIZE, CAPTION, 400);
        cdnLine.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        cdnLine.setSingleLine(true);
        cdnLine.setEllipsize(android.text.TextUtils.TruncateAt.END);
        cdnLine.setVisibility(GONE);
        LayoutParams cdnParams = new LayoutParams(LayoutParams.MATCH_PARENT, px(HudStyle.CDN_LINE_HEIGHT));
        cdnParams.topMargin = px(HudStyle.CDN_TOP_MARGIN);
        addView(cdnLine, cdnParams);
    }

    int px(float reference) {
        return Math.max(1, Math.round(reference * designDp * density));
    }

    private LinearLayout column() {
        LinearLayout view = new LinearLayout(getContext());
        view.setOrientation(VERTICAL);
        return view;
    }

    private LinearLayout row(int margin) {
        LinearLayout view = new LinearLayout(getContext());
        view.setOrientation(HORIZONTAL);
        view.setGravity(Gravity.CENTER_VERTICAL);
        LayoutParams params = new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
        if (margin != 0) params.topMargin = px(margin);
        addView(view, params);
        return view;
    }

    private void heroRow(TextView left, TextView right, int height, int margin) {
        LinearLayout row = row(margin);
        row.setGravity(Gravity.TOP);
        row.setBaselineAligned(true);
        row.setMinimumHeight(px(height));
        left.setGravity(Gravity.START | Gravity.TOP);
        right.setGravity(Gravity.END | Gravity.TOP);
        lineHeight(left, height);
        lineHeight(right, height);
        right.setMaxWidth(px(HudStyle.HERO_RIGHT_MAX));
        row.addView(left, new LayoutParams(0, LayoutParams.WRAP_CONTENT, 1));
        LayoutParams rightParams = new LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT);
        rightParams.leftMargin = px(HudStyle.HERO_COLUMN_GAP);
        row.addView(right, rightParams);
    }

    private void lineHeight(TextView view, float reference) {
        view.setLineHeight(Math.max(px(reference), view.getPaint().getFontMetricsInt(null)));
    }

    private static Typeface font(int weight) {
        return Typeface.create(Typeface.create("sans-serif", Typeface.NORMAL), weight, false);
    }

    private TextView text(float size, int color, int weight) {
        TextView view = new TextView(getContext());
        view.setTextSize(TypedValue.COMPLEX_UNIT_SP, size * designDp);
        view.setTextColor(color);
        view.setTypeface(font(weight));
        view.setFontFeatureSettings("'tnum' 1");
        view.setIncludeFontPadding(false);
        view.setShadowLayer(px(3), 0, px(1), 0x7A000000);
        return view;
    }

    private void rule(int margin) {
        View view = new View(getContext());
        view.setBackgroundColor(0x30FFFFFF);
        LayoutParams params = new LayoutParams(LayoutParams.MATCH_PARENT, px(1));
        params.topMargin = px(margin);
        addView(view, params);
    }

    private TextView metric(int label) {
        LinearLayout row = row(7);
        row.setMinimumHeight(px(22.5f));
        TextView name = text(18, SECONDARY, 400);
        label(name, label);
        name.setMaxWidth(px(166));
        lineHeight(name, 22.5f);
        row.addView(name, new LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT));
        TextView value = text(18, METRIC_VALUE, 550);
        value.setGravity(Gravity.END);
        lineHeight(value, 22.5f);
        LayoutParams params = new LayoutParams(0, LayoutParams.WRAP_CONTENT, 1);
        params.leftMargin = px(12);
        row.addView(value, params);
        return value;
    }

    private void label(TextView view, int id) {
        localizedLabels.put(view, id);
        view.setText(string(id));
    }

    private void refreshLanguage() {
        LocaleList current = AppLanguage.locales(getContext());
        if (current.equals(locales)) return;
        locales = current;
        localized = AppLanguage.localized(getContext());
        for (Map.Entry<TextView, Integer> label : localizedLabels.entrySet())
            label.getKey().setText(string(label.getValue()));
        shownRange = null;
    }

    private String string(int id) { return localized.getString(id); }

    boolean update(CropState.Snapshot snapshot, ReceiveRate receiveRate, int connection,
            CdnConnectionState.Observation observation, CdnEvidence.Location location) {
        refreshLanguage();
        // Keep the old HUD visibility condition: actual playback metric evidence.
        String rate = receiveRate.hudValue(snapshot);
        boolean available = snapshot.dimensions != null || snapshot.dynamicRange != null
            || snapshot.frameRate != null || snapshot.audioOutput != null || rate != null;
        String cdn = available && observation != null && observation.context == snapshot.session
            && "play_start_observed".equals(snapshot.playback)
            ? CdnPresentation.line(observation, location, locales.get(0)) : null;
        boolean showCdn = cdn != null;
        if (showCdn) setText(cdnLine, cdn);
        if (cdnLine.getVisibility() != (showCdn ? VISIBLE : GONE)) {
            cdnLine.setVisibility(showCdn ? VISIBLE : GONE);
            setMinimumHeight(px(showCdn ? HudStyle.CDN_MIN_HEIGHT : HudStyle.MIN_HEIGHT));
        }
        if (!available) {
            graph.update(receiveRate.history(snapshot));
            return false;
        }

        String resolution = snapshot.dimensions == null ? string(R.string.hud_unknown)
            : snapshot.dimensions.replace("×", " × ");
        setText(dimensions, resolution);
        dimensions.setContentDescription(localized.getString(R.string.hud_crop_description, resolution));
        updateRange(HudStyle.Range.of(snapshot.dynamicRange));
        String observedCodec = HudStyle.codecName(snapshot.decoderType);
        setText(codec, observedCodec == null ? string(R.string.hud_unknown) : observedCodec);
        ((View) fps.getParent()).setVisibility(snapshot.frameRate == null ? GONE : VISIBLE);
        if (snapshot.frameRate != null) setText(fps, snapshot.frameRate);
        String output = snapshot.audioOutput == null ? string(R.string.hud_unknown)
            : snapshot.audioOutput.replace(" · —", "");
        setText(audio, output);

        setText(networkLabel, localized.getString(R.string.hud_download_connection, string(connection)));
        String empty = string(receiveRate.unavailable(snapshot) ? R.string.hud_unavailable : R.string.hud_waiting);
        if (rate == null) {
            networkValue.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18 * designDp);
            lineHeight(networkValue, 32.2f);
            setText(networkValue, empty);
        } else {
            networkValue.setTextSize(TypedValue.COMPLEX_UNIT_SP, 28 * designDp);
            lineHeight(networkValue, 32.2f);
            if (!rate.contentEquals(networkValue.getText())) {
                SpannableString reading = new SpannableString(rate);
                int unitStart = rate.lastIndexOf(' ') + 1;
                reading.setSpan(new RelativeSizeSpan(18f / 28f), unitStart, rate.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                reading.setSpan(new ForegroundColorSpan(UNIT), unitStart, rate.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                reading.setSpan(new TypefaceSpan(font(500)), unitStart, rate.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                networkValue.setText(reading);
            }
        }
        boolean hasPoints = graph.update(receiveRate.history(snapshot));
        graphEmpty.setVisibility(hasPoints ? GONE : VISIBLE);
        if (!hasPoints) setText(graphEmpty, empty);
        return true;
    }

    private void updateRange(HudStyle.Range style) {
        if (shownRange == style) return;
        shownRange = style;
        range.setTextColor(style.foreground);
        range.setText(string(style.label));
        range.setContentDescription(style == HudStyle.Range.DOLBY_VISION
            ? string(R.string.hud_dolby_decoder) : string(style.label));
    }

    private static void setText(TextView view, String text) {
        if (!text.contentEquals(view.getText())) view.setText(text);
    }
}
