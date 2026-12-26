package com.atvdiagnostics;

import android.content.Context;
import android.app.Dialog;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
import android.graphics.drawable.ColorDrawable;
import android.text.InputFilter;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.TextUtils;
import android.text.style.ForegroundColorSpan;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.EditText;
import android.widget.TextView;


import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.Locale;

/** Native 16:9 dashboard. Coordinates and type sizes follow the 1920 x 1080 reference. */
final class DashboardView extends FrameLayout {
    static final String REPOSITORY = "https://github.com/aud-sin/ATV-Diagnostics";
    private static final int INK = 0xFFF5F5F7, MUTED = 0xFFA8A9AF, MINT = 0xFF83D8A8;
    private static final int LINE = 0xFF46464D, RED = 0xFFFF8F93;
    private static final int LEFT = 921, RIGHT = 784, CARD_HEIGHT = 684;
    private final MainActivity activity;
    private final float scale;
    private final boolean settings, logsPage;
    private Button overviewTab, settingsTab, authorization, permission, record, accessibility, repository, license, notices;
    private Button back, logsEntry, select, selectAll, exportSelected, deleteSelected;
    private Button systemLanguage, chineseLanguage, englishLanguage;
    private SwitchRow cdnGeoIp;
    private SwitchRow service, hud;
    private TextView shortcut, serviceStatus, recordStatus, recordTimer, recordNeed, historyMeta, footer;
    private FrameLayout historyCard;
    private ScrollView historyScroll;
    private LinearLayout historyList;
    private List<SessionHistory.Entry> entries = Collections.emptyList();
    private final Set<File> selected = new HashSet<>();
    private boolean selecting, busy, historyReady;

    DashboardView(MainActivity activity, float scale, boolean settings, boolean logsPage) {
        super(activity);
        this.activity = activity;
        this.scale = scale;
        this.settings = settings;
        this.logsPage = logsPage;
        setClipChildren(false);
        setClipToPadding(false);
        setBackground(gradient(0, 0, new int[]{0xFF1B1C21, 0xFF0C0D10, 0xFF090A0D}));
        header();
        if (logsPage) logsPage();
        else if (settings) settingsPage();
        else overviewPage();
        footer();
    }

    private String s(int id) { return getContext().getString(id); }
    private int px(float value) { return Math.max(1, Math.round(value * scale)); }

    private void place(FrameLayout parent, View child, int x, int y, int width, int height) {
        LayoutParams p = new LayoutParams(px(width), px(height));
        p.leftMargin = Math.round(x * scale);
        p.topMargin = Math.round(y * scale);
        parent.addView(child, p);
    }

    private GradientDrawable gradient(int radius, int stroke, int... colors) {
        GradientDrawable d = new GradientDrawable(GradientDrawable.Orientation.TL_BR, colors);
        d.setCornerRadius(radius == 0 ? 0 : px(radius));
        if (stroke != 0) d.setStroke(px(1), stroke);
        return d;
    }

    private FrameLayout panel(FrameLayout parent, int x, int y, int width, int height, int radius, int... colors) {
        FrameLayout frame = new FrameLayout(getContext());
        frame.setClipChildren(false);
        frame.setClipToPadding(false);
        frame.setBackground(gradient(radius, LINE, colors));
        place(parent, frame, x, y, width, height);
        return frame;
    }

    private FrameLayout card(int x, int y, int width, int height) {
        FrameLayout frame = panel(this, x, y, width, height, 36, 0xFF303137, 0xFF1C1D22, 0xFF202126);
        frame.setElevation(px(12));
        return frame;
    }

    private void type(TextView view, int size, int weight, int color) {
        view.setTextSize(TypedValue.COMPLEX_UNIT_PX, size * scale);
        view.setTypeface(Typeface.create(Typeface.create("sans-serif", Typeface.NORMAL), weight, false));
        view.setTextColor(color);
        view.setIncludeFontPadding(false);
        view.setGravity(Gravity.CENTER_VERTICAL | Gravity.START);
        view.setPadding(0, 0, 0, 0);
    }

    private TextView text(FrameLayout parent, String value, int x, int y, int width, int height,
                          int size, int weight, int color) {
        TextView view = new TextView(getContext());
        type(view, size, weight, color);
        view.setText(value);
        place(parent, view, x, y, width, height);
        return view;
    }

    private StateListDrawable controlBackground(int radius, boolean primary, boolean selected, boolean filled) {
        int[] normal = primary ? new int[]{0xFFECECF1, 0xFFC7C8D0}
            : selected ? new int[]{0xFF505157, 0xFF35363C}
            : filled ? new int[]{0xFF3A3B41, 0xFF2A2B30} : new int[]{Color.TRANSPARENT, Color.TRANSPARENT};
        int[] focused = primary ? new int[]{0xFFFFFFFF, 0xFFE0E0E7} : new int[]{0xFF53545B, 0xFF393A40};
        GradientDrawable highlight = gradient(radius, 0, focused);
        highlight.setStroke(px(3), 0xFFF4F4F8);
        StateListDrawable state = new StateListDrawable();
        state.addState(new int[]{android.R.attr.state_focused, android.R.attr.state_enabled}, highlight);
        state.addState(new int[]{}, gradient(radius, primary ? 0xFFFAFAFF : (filled || selected ? LINE : 0), normal));
        return state;
    }

    private void focusable(View view, String tag, Runnable action) {
        view.setId(View.generateViewId());
        view.setTag(tag);
        view.setFocusable(true);
        view.setClickable(true);
        view.setDefaultFocusHighlightEnabled(false);
        view.setOnClickListener(v -> action.run());
        view.setOnFocusChangeListener((v, focused) -> {
            v.animate().scaleX(focused ? 1.015f : 1f).scaleY(focused ? 1.015f : 1f).setDuration(150).start();
            v.setTranslationZ(focused ? px(9) : 0);
        });
    }

    private Button button(FrameLayout parent, String tag, String title, int x, int y, int width,
                          int height, int size, int radius, boolean primary, boolean selected, boolean filled,
                          Runnable action) {
        Button view = new Button(getContext());
        view.setAllCaps(false);
        view.setMinWidth(0);
        view.setMinHeight(0);
        view.setMinimumWidth(0);
        view.setMinimumHeight(0);
        view.setStateListAnimator(null);
        view.setElevation(0);
        view.setBackground(controlBackground(radius, primary, selected, filled));
        type(view, size, 550, primary ? 0xFF17181B : selected || filled ? INK : MUTED);
        view.setGravity(Gravity.CENTER);
        view.setText(title);
        focusable(view, tag, action);
        place(parent, view, x, y, width, height);
        return view;
    }

    private void header() {
        glyph(this, "brand", 94, 74, 64);
        text(this, s(R.string.app_name), 180, 74, 1100, 64, 36, 650, INK);
        FrameLayout nav = panel(this, 1458, 65, 368, 82, 40, 0xFF292A30, 0xFF202126);
        overviewTab = button(nav, "overview", s(R.string.overview), 7, 7, 173, 68, 27, 32,
            false, !settings, false, () -> activity.showPage(false, "overview"));
        settingsTab = button(nav, "settings", s(R.string.settings), 188, 7, 173, 68, 27, 32,
            false, settings, false, () -> activity.showPage(true, "settings"));
        linkHorizontal(overviewTab, settingsTab);
        if (logsPage) {
            back = button(this, "back", "‹", 94, 192, 72, 62, 40, 20, false, false, true,
                () -> activity.showPage(true, "logs_entry"));
            back.setContentDescription(s(R.string.back));
            text(this, s(R.string.settings) + " /", 188, 191, 165, 65, 26, 400, MUTED);
            text(this, s(R.string.diagnostic_logs), 360, 191, 1400, 65, 46, 620, INK);
        } else text(this, s(settings ? R.string.settings : R.string.dashboard), 94, 191, 1732, 65, 46, 620, INK);
    }

    private void heading(FrameLayout card, String icon, int title, int description, int width, int y) {
        glyph(card, icon, 40, y, 67);
        text(card, s(title), 130, y - 3, width - 170, 44, 34, 650, INK);
        text(card, s(description), 130, y + 43, width - 170, 57, 23, 400, MUTED)
            .setGravity(Gravity.TOP | Gravity.START);
    }

    private void rule(FrameLayout card, int width, int y) {
        View line = new View(getContext());
        line.setBackgroundColor(LINE);
        place(card, line, 40, y, width - 80, 1);
    }

    private void overviewPage() {
        int width = 852;
        FrameLayout serviceCard = card(94, 279, width, 380);
        heading(serviceCard, "bars", R.string.service, R.string.service_desc, width, 40);
        service = new SwitchRow(serviceCard, "service", 24, 155, width - 48, 84,
            () -> activity.toggleService());
        service.label.setText(s(R.string.service_toggle));
        rule(serviceCard, width, 260);
        serviceStatus = text(serviceCard, "", 40, 287, width - 80, 57, 24, 400, MUTED);

        FrameLayout hudCard = card(974, 279, width, 380);
        heading(hudCard, "screen", R.string.hud, R.string.hud_desc, width, 40);
        hud = new SwitchRow(hudCard, "hud", 24, 155, width - 48, 84, () -> activity.toggleHud());
        hud.label.setText(s(R.string.show_hud));
        hud.setContentDescription(s(R.string.show_hud));
        rule(hudCard, width, 260);
        text(hudCard, s(R.string.key_status), 40, 287, 520, 57, 25, 500, MUTED);
        shortcut = text(hudCard, "", 545, 287, width - 585, 57, 24, 400, MUTED);
        shortcut.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
    }

    private void settingsPage() {
        FrameLayout prefs = card(94, 279, LEFT, CARD_HEIGHT);
        glyph(prefs, "globe", 40, 35, 67);
        text(prefs, s(R.string.preferences), 130, 35, LEFT - 170, 67, 34, 650, INK);
        text(prefs, s(R.string.language), 40, 119, LEFT - 80, 40, 27, 590, INK);
        FrameLayout segment = panel(prefs, 40, 169, LEFT - 80, 79, 23, 0xFF1D1E22, 0xFF18191D);
        String language = AppLanguage.preference(activity);
        systemLanguage = button(segment, "system", s(R.string.system), 8, 8, 268, 63, 24, 17,
            false, AppLanguage.SYSTEM.equals(language), false, () -> activity.selectLanguage(AppLanguage.SYSTEM));
        chineseLanguage = button(segment, "zh", "简体中文", 286, 8, 268, 63, 24, 17,
            false, AppLanguage.CHINESE.equals(language), false, () -> activity.selectLanguage(AppLanguage.CHINESE));
        englishLanguage = button(segment, "en", "English", 564, 8, 269, 63, 24, 17,
            false, AppLanguage.ENGLISH.equals(language), false, () -> activity.selectLanguage(AppLanguage.ENGLISH));
        linkHorizontal(systemLanguage, chineseLanguage);
        linkHorizontal(chineseLanguage, englishLanguage);
        text(prefs, s(R.string.language_desc), 40, 256, LEFT - 80, 55, 23, 400, MUTED);
        rule(prefs, LEFT, 327);
        // The whole settings row is a single focusable native button.
        accessibility = button(prefs, "accessibility", "", 24, 337, LEFT - 48, 103, 25, 22,
            false, false, false, activity::openAccessibility);
        accessibility.setGravity(Gravity.START | Gravity.TOP);
        text(prefs, s(R.string.key_settings), 40, 343, 570, 40, 26, 590, INK);
        text(prefs, s(R.string.access_desc), 40, 382, 570, 55, 22, 400, MUTED);
        shortcut = text(prefs, "", 618, 345, LEFT - 660, 80, 23, 400, MUTED);
        shortcut.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
        // Keep text above the focus surface while leaving the button as the only focus target.
        accessibility.setOnFocusChangeListener((v, focused) -> {
            v.animate().scaleX(focused ? 1.015f : 1f).scaleY(focused ? 1.015f : 1f).setDuration(150).start();
        });
        rule(prefs, LEFT, 450);
        cdnGeoIp = new SwitchRow(prefs, "cdn_geoip", 24, 457, LEFT - 48, 104, activity::toggleCdnGeoIp);
        cdnGeoIp.label.setText(s(R.string.cdn_geoip));
        type(cdnGeoIp.label, 26, 590, INK);
        cdnGeoIp.label.getLayoutParams().height = px(48);
        text(cdnGeoIp, s(R.string.cdn_geoip_desc), 16, 48, 650, 48, 22, 400, MUTED);
        rule(prefs, LEFT, 570);
        logsEntry = button(prefs, "logs_entry", "", 24, 578, LEFT - 48, 92, 25, 22,
            false, false, false, activity::showLogs);
        logsEntry.setContentDescription(s(R.string.diagnostic_logs));
        logsEntry.setOnFocusChangeListener((v, focused) -> v.animate().scaleX(focused ? 1.015f : 1f)
            .scaleY(focused ? 1.015f : 1f).setDuration(150).start());
        text(prefs, s(R.string.diagnostic_logs), 40, 580, 730, 42, 26, 590, INK);
        text(prefs, s(R.string.diagnostic_logs_desc), 40, 620, 730, 44, 22, 400, MUTED);
        TextView arrow = text(prefs, "›", 820, 582, 60, 82, 36, 400, MUTED);
        arrow.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);

        FrameLayout about = card(1042, 279, RIGHT, CARD_HEIGHT);
        text(about, s(R.string.about), 40, 35, RIGHT - 80, 43, 34, 650, INK);
        text(about, s(R.string.about_desc), 40, 83, RIGHT - 80, 42, 23, 400, MUTED);
        glyph(about, "brand", 40, 145, 62);
        text(about, s(R.string.app_name), 124, 145, RIGHT - 164, 62, 30, 650, INK);
        rule(about, RIGHT, 229);
        text(about, s(R.string.version), 40, 241, 340, 62, 25, 400, INK);
        TextView version = text(about, activity.version(), 380, 241, RIGHT - 420, 62, 22, 400, MUTED);
        version.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
        rule(about, RIGHT, 315);
        repository = infoButton(about, "repo", "GitHub", "aud-sin/ATV-Diagnostics  ›", 322, activity::openRepository);
        rule(about, RIGHT, 400);
        license = infoButton(about, "license", s(R.string.license), "MIT  ›", 407, activity::showProjectLicense);
        rule(about, RIGHT, 485);
        notices = infoButton(about, "notices", s(R.string.third_party), "›", 492, activity::showThirdParty);
        text(about, s(R.string.independent), 40, 590, RIGHT - 80, 54, 22, 400, MUTED);
    }

    private Button infoButton(FrameLayout panel, String tag, String label, String value, int y, Runnable action) {
        Button button = button(panel, tag, "", 24, y, RIGHT - 48, 72, 25, 18, false, false, false, action);
        button.setContentDescription(label + " " + value);
        text(panel, label, 40, y, 370, 72, 25, 400, INK);
        TextView right = text(panel, value, 365, y, RIGHT - 405, 72, 22, 400, MUTED);
        right.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
        button.setOnFocusChangeListener((v, focused) -> {
            v.animate().scaleX(focused ? 1.015f : 1f).scaleY(focused ? 1.015f : 1f).setDuration(150).start();
        });
        return button;
    }

    private void logsPage() {
        int recordWidth = 506, historyWidth = 1199;
        FrameLayout recording = card(94, 279, recordWidth, 505);
        glyph(recording, "record", 40, 55, 67);
        text(recording, s(R.string.sessions), 124, 40, 342, 44, 32, 650, INK);
        text(recording, s(R.string.sessions_desc), 124, 88, 342, 94, 23, 400, MUTED)
            .setGravity(Gravity.TOP | Gravity.START);
        recordStatus = text(recording, "", 40, 201, 290, 48, 25, 400, MUTED);
        recordTimer = text(recording, "", 322, 201, 144, 48, 25, 400, INK);
        recordTimer.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
        record = button(recording, "record", "", 40, 267, 426, 72, 25, 22,
            true, false, true, activity::toggleRecording);
        rule(recording, recordWidth, 361);
        text(recording, s(R.string.record_optional), 40, 374, 426, 71, 22, 400, MUTED);
        recordNeed = text(recording, s(R.string.record_need), 40, 448, 426, 44, 22, 400, RED);

        historyCard = card(627, 279, historyWidth, CARD_HEIGHT);
        text(historyCard, s(R.string.saved_logs), 36, 31, 345, 43, 34, 650, INK);
        historyMeta = text(historyCard, "", 36, 75, 345, 38, 22, 400, MUTED);
        select = button(historyCard, "select", s(R.string.select_logs), 1011, 34, 152, 62, 24, 20,
            false, false, true, () -> { if (!exitSelection()) { selecting = true; renderHistory("select_all"); } });
        selectAll = button(historyCard, "select_all", "", 379, 34, 208, 62, 22, 20,
            false, false, false, () -> {
                if (selected.size() == entries.size()) selected.clear();
                else for (SessionHistory.Entry entry : entries) selected.add(entry.file);
                renderHistory("select_all");
            });
        exportSelected = button(historyCard, "export_selected", s(R.string.export_selected), 599, 34, 200, 62, 22, 20,
            false, false, true, () -> activity.chooseBatchExport(selectedFiles()));
        deleteSelected = button(historyCard, "delete_selected", s(R.string.delete_selected), 811, 34, 188, 62, 22, 20,
            false, false, true, () -> activity.confirmDelete(selectedFiles()));
        deleteSelected.setTextColor(RED);
        historyScroll = new ScrollView(getContext());
        historyScroll.setFillViewport(true);
        historyScroll.setClipToPadding(false);
        historyScroll.setVerticalScrollBarEnabled(true);
        historyScroll.setFocusable(false);
        historyList = new LinearLayout(getContext());
        historyList.setOrientation(LinearLayout.VERTICAL);
        historyScroll.addView(historyList, new ScrollView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        place(historyCard, historyScroll, 31, 126, 1137, 527);
        renderHistory(null);
    }

    private List<File> selectedFiles() {
        List<File> files = new ArrayList<>();
        for (SessionHistory.Entry entry : entries) if (selected.contains(entry.file)) files.add(entry.file);
        return files;
    }

    boolean exitSelection() {
        if (!selecting) return false;
        selecting = false;
        selected.clear();
        renderHistory("select");
        return true;
    }

    void setHistory(List<SessionHistory.Entry> next, boolean ready) {
        if (!logsPage || entries.equals(next) && historyReady == ready) return;
        View focused = findFocus();
        String focus = focused != null && focused.getTag() instanceof String ? (String) focused.getTag() : null;
        entries = next;
        historyReady = ready;
        Set<File> available = new HashSet<>();
        for (SessionHistory.Entry entry : entries) available.add(entry.file);
        selected.retainAll(available);
        if (entries.isEmpty()) selecting = false;
        renderHistory(focus);
    }

    private void renderHistory(String focus) {
        int scroll = historyScroll.getScrollY();
        historyList.removeAllViews();
        long total = 0;
        for (SessionHistory.Entry entry : entries) total += entry.size;
        historyMeta.setText(!historyReady ? "" : selecting ? getContext().getString(R.string.selected_count, selected.size())
            : getContext().getString(R.string.file_count, entries.size()) + " · " + SessionPresentation.size(total, locale()));
        if (entries.isEmpty()) {
            TextView empty = new TextView(getContext());
            type(empty, 26, 500, MUTED);
            empty.setGravity(Gravity.CENTER);
            empty.setText(historyReady ? s(R.string.no_session) + "\n" + s(R.string.no_session_desc) : s(R.string.loading_logs));
            historyList.addView(empty, new LinearLayout.LayoutParams(-1, px(527)));
        } else for (SessionHistory.Entry entry : entries) {
            FrameLayout row = new FrameLayout(getContext());
            boolean checked = selected.contains(entry.file);
            row.setBackground(controlBackground(17, false, checked, false));
            String tag = "log:" + entry.file.getName();
            focusable(row, tag, () -> {
                if (selecting) {
                    if (!selected.add(entry.file)) selected.remove(entry.file);
                    renderHistory(tag);
                } else activity.showLogDetails(entry);
            });
            row.setContentDescription(activity.entryName(entry) + " · " + activity.entryDuration(entry)
                + " · " + SessionPresentation.size(entry.size, locale()) + (checked ? " · " + s(R.string.selected) : ""));
            glyph(row, "file", 19, 22, 50);
            TextView name = text(row, activity.entryName(entry), 90, 15, 810, 38, 26, 550, INK);
            name.setSingleLine(true); name.setEllipsize(TextUtils.TruncateAt.END);
            String meta = (entry.name == null ? "" : SessionPresentation.date(entry.start, locale(), s(R.string.unknown)) + " · ")
                + activity.entryDuration(entry) + (entry.interrupted ? " · " + s(R.string.interrupted) : "");
            TextView summary = text(row, meta, 90, 53, 810, 30, 20, 400, MUTED);
            summary.setSingleLine(true); summary.setEllipsize(TextUtils.TruncateAt.END);
            TextView size = text(row, SessionPresentation.size(entry.size, locale()), 905, 10, 146, 75, 22, 400, MUTED);
            size.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
            TextView arrow = text(row, selecting ? checked ? "✓" : "○" : "›", 1060, 10, 57, 75, 31, 400, MUTED);
            arrow.setGravity(Gravity.CENTER);
            historyList.addView(row, new LinearLayout.LayoutParams(-1, px(95)));
            View separator = new View(getContext());
            separator.setBackgroundColor(0xFF38393F);
            LinearLayout.LayoutParams divider = new LinearLayout.LayoutParams(-1, px(1));
            divider.setMargins(px(16), 0, px(16), 0);
            historyList.addView(separator, divider);
        }
        setText(select, s(selecting ? R.string.done : R.string.select_logs));
        selectAll.setVisibility(selecting ? VISIBLE : GONE);
        deleteSelected.setVisibility(selecting ? VISIBLE : GONE);
        exportSelected.setVisibility(selecting ? VISIBLE : GONE);
        setText(selectAll, s(selected.size() == entries.size() ? R.string.clear_selection : R.string.select_all));
        updateHistoryControls();
        if (focus != null) {
            View target = findViewWithTag(focus);
            if (target != null && target.isFocusable() && target.isShown()) target.requestFocus();
            else if (focus.startsWith("log:") || focus.equals("select")) {
                View fallback = firstHistoryRow();
                (fallback != null ? fallback : back).requestFocus();
            }
        }
        historyScroll.post(() -> {
            if (focus == null || !focus.startsWith("log:")) historyScroll.scrollTo(0, scroll);
        });
    }

    private View firstHistoryRow() {
        return entries.isEmpty() ? null : historyList.getChildAt(0);
    }

    View initialLogFocus() {
        View first = firstHistoryRow();
        return first == null ? back : first;
    }

    interface DialogAction { void run(int choice, String value); }

    /** Remote-friendly native log dialog using the same surfaces and focus states as the dashboard. */
    void logDialog(String title, String description, String initialName, String[] labels,
                   boolean[] available, int danger, DialogAction action, Runnable onBack) {
        Dialog dialog = new Dialog(activity);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        ScrollView scroll = new ScrollView(getContext()) {
            @Override protected void onMeasure(int width, int height) {
                int available = MeasureSpec.getMode(height) == MeasureSpec.UNSPECIFIED ? px(850) : MeasureSpec.getSize(height);
                super.onMeasure(width, MeasureSpec.makeMeasureSpec(Math.min(px(850), available), MeasureSpec.AT_MOST));
            }
        };
        scroll.setBackground(gradient(36, 0xFF575860, 0xFF35363D, 0xFF23242A));
        scroll.setClipToPadding(false);
        LinearLayout content = new LinearLayout(getContext());
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(px(38), px(38), px(38), px(38));
        scroll.addView(content);
        TextView heading = new TextView(getContext());
        type(heading, 36, 650, INK);
        heading.setText(title);
        heading.setMaxLines(3);
        heading.setEllipsize(TextUtils.TruncateAt.END);
        content.addView(heading, new LinearLayout.LayoutParams(-1, -2));
        TextView details = new TextView(getContext());
        type(details, 23, 400, MUTED);
        details.setText(description);
        details.setLineSpacing(px(10), 1f);
        LinearLayout.LayoutParams detailsParams = new LinearLayout.LayoutParams(-1, -2);
        detailsParams.setMargins(0, px(12), 0, px(24));
        content.addView(details, detailsParams);
        EditText input = initialName == null ? null : new EditText(getContext());
        if (input != null) {
            type(input, 26, 400, INK);
            input.setBackground(controlBackground(20, false, false, true));
            input.setPadding(px(20), 0, px(20), 0);
            input.setSingleLine(true);
            input.setFilters(new InputFilter[]{new InputFilter.LengthFilter(80)});
            input.setText(initialName);
            input.setSelectAllOnFocus(true);
            input.setContentDescription(title);
            input.setId(View.generateViewId());
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, px(80));
            params.bottomMargin = px(12);
            content.addView(input, params);
        }
        View first = input;
        View previous = input;
        for (int i = 0; i < labels.length; i++) {
            int choice = i;
            Button button = new Button(getContext());
            button.setAllCaps(false);
            button.setStateListAnimator(null);
            button.setBackground(controlBackground(22, i == 0, false, true));
            type(button, 25, 550, i == 0 ? 0xFF17181B : i == danger ? RED : INK);
            button.setGravity(Gravity.CENTER);
            button.setText(labels[i]);
            focusable(button, "dialog_" + i, () -> {
                String value = input == null ? "" : input.getText().toString();
                dialog.dismiss();
                action.run(choice, value);
            });
            enabled(button, available[i]);
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, px(labels[i].contains("\n") ? 92 : 72));
            params.topMargin = px(12);
            content.addView(button, params);
            if (available[i]) {
                if (first == null) first = button;
                if (previous != null) linkVertical(previous, button);
                previous = button;
            }
        }
        dialog.setContentView(scroll);
        dialog.setCanceledOnTouchOutside(false);
        if (onBack != null) dialog.setOnCancelListener(d -> onBack.run());
        Window window = dialog.getWindow();
        if (window != null) {
            window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            window.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
            window.setDimAmount(.65f);
            window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
                | WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN);
        }
        dialog.show();
        if (window != null) window.setLayout(px(730), ViewGroup.LayoutParams.WRAP_CONTENT);
        if (first != null) first.requestFocus();
    }

    private void updateHistoryControls() {
        enabled(select, !entries.isEmpty());
        enabled(selectAll, selecting && !entries.isEmpty());
        enabled(deleteSelected, selecting && !selected.isEmpty() && !busy);
        enabled(exportSelected, selecting && !selected.isEmpty() && !busy);
        updateNavigation();
    }

    private void footer() {
        footer = text(this, "", 94, 994, 760, 40, 22, 400, MUTED);
        authorization = button(this, "authorization", s(R.string.adb_authorize), 865, 981, 450, 63, 23,
            20, false, false, true, activity::openLogAuthorization);
        permission = button(this, "permission", s(R.string.overlay_permission), 1345, 981, 481, 63, 23,
            20, false, false, true, activity::openOverlayPermission);
    }

    private CharSequence state(String value, int color) {
        SpannableString text = new SpannableString("●  " + value);
        text.setSpan(new ForegroundColorSpan(color), 0, 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        return text;
    }

    private void enabled(View view, boolean enabled) {
        if (view.isEnabled() != enabled) {
            view.setEnabled(enabled);
            view.setFocusable(enabled);
            view.setAlpha(enabled ? 1 : 0.42f);
        }
    }

    private void setText(TextView view, CharSequence value) {
        if (!TextUtils.equals(view.getText(), value)) view.setText(value);
    }

    private void describe(View view, String value) {
        if (!TextUtils.equals(view.getContentDescription(), value)) view.setContentDescription(value);
    }

    void refresh(boolean logs, boolean overlayAllowed, boolean running, boolean hudEnabled,
                 boolean keyEnabled, SessionLog session, boolean exporting) {
        DashboardState controls = new DashboardState(logs, overlayAllowed, running, hudEnabled, session.active());
        boolean authorizationFocused = authorization.hasFocus();
        setText(footer, state(s(logs ? R.string.permission : R.string.log_missing), logs ? MINT : RED));
        authorization.setVisibility(logs ? GONE : VISIBLE);
        permission.setVisibility(overlayAllowed ? GONE : VISIBLE);
        if (shortcut != null) setText(shortcut, s(keyEnabled ? R.string.enabled : R.string.disabled) + (settings ? "  ›" : ""));
        if (logsPage) {
            boolean active = controls.recording;
            setText(recordStatus, state(s(active ? R.string.recording : R.string.idle), active ? RED : MUTED));
            setText(recordTimer, active ? SessionPresentation.duration(session.durationMs()) : "");
            setText(record, (active ? "■  " : "○  ") + s(active ? R.string.stop_recording : R.string.start_recording));
            setText(recordNeed, session.error() != null ? getContext().getString(R.string.file_error, session.error())
                : !running ? s(R.string.record_need) : "");
            enabled(record, controls.recordControl);
            busy = exporting;
            updateHistoryControls();
        } else if (settings) {
            describe(accessibility, s(R.string.key_settings) + " " + s(keyEnabled ? R.string.enabled : R.string.disabled));
            boolean geoEnabled = new CdnSettings(activity).enabled();
            cdnGeoIp.setChecked(geoEnabled);
            describe(cdnGeoIp, s(R.string.cdn_geoip) + " " + s(geoEnabled ? R.string.enabled : R.string.disabled));
        } else {
            setText(serviceStatus, state(s(running ? R.string.running : R.string.stopped), running ? MINT : MUTED));
            service.setChecked(running);
            describe(service, s(R.string.service) + " " + s(running ? R.string.running : R.string.stopped));
            enabled(service, controls.serviceControl);
            hud.setChecked(controls.hudPreference);
            enabled(hud, controls.hudControl);
        }
        updateNavigation();
        if (logs && authorizationFocused) (logsPage ? back : settings ? settingsTab : service).requestFocus();
    }

    private Locale locale() { return getResources().getConfiguration().getLocales().get(0); }

    private static void linkHorizontal(View left, View right) {
        left.setNextFocusRightId(right.getId());
        right.setNextFocusLeftId(left.getId());
    }

    private static void linkVertical(View upper, View lower) {
        upper.setNextFocusDownId(lower.getId());
        lower.setNextFocusUpId(upper.getId());
    }

    private int id(View view) { return view == null ? View.NO_ID : view.getId(); }

    private void updateNavigation() {
        if (authorization == null) return;
        boolean authorize = authorization.isShown(), overlayPermission = permission.isShown();
        View leftFooter = authorize ? authorization : overlayPermission ? permission : null;
        View rightFooter = overlayPermission ? permission : authorize ? authorization : null;
        authorization.setNextFocusRightId(overlayPermission ? permission.getId() : View.NO_ID);
        permission.setNextFocusLeftId(authorize ? authorization.getId() : View.NO_ID);
        if (logsPage) {
            View first = firstHistoryRow();
            View header = selecting ? selectAll : select.isEnabled() ? select : first;
            View left = record.isEnabled() ? record : back;
            overviewTab.setNextFocusDownId(back.getId());
            settingsTab.setNextFocusDownId(id(header != null ? header : back));
            back.setNextFocusUpId(overviewTab.getId());
            back.setNextFocusDownId(id(record.isEnabled() ? record : header));
            back.setNextFocusRightId(id(header != null ? header : settingsTab));
            record.setNextFocusUpId(back.getId());
            record.setNextFocusRightId(id(first != null ? first : header));
            record.setNextFocusDownId(id(leftFooter));
            List<View> controls = new ArrayList<>();
            for (View view : new View[]{selectAll, exportSelected, deleteSelected, select}) {
                if (view.isShown() && view.isEnabled()) controls.add(view);
            }
            for (int i = 0; i < controls.size(); i++) {
                View control = controls.get(i);
                control.setNextFocusLeftId(id(i == 0 ? left : controls.get(i - 1)));
                control.setNextFocusRightId(id(i + 1 < controls.size() ? controls.get(i + 1) : null));
                control.setNextFocusUpId(settingsTab.getId());
                control.setNextFocusDownId(id(first != null ? first : rightFooter));
            }
            View previous = controls.isEmpty() ? back : controls.get(0);
            for (int i = 0; i < entries.size(); i++) {
                View row = historyList.getChildAt(i * 2);
                row.setNextFocusUpId(previous.getId());
                row.setNextFocusDownId(id(i + 1 < entries.size() ? historyList.getChildAt((i + 1) * 2) : rightFooter));
                row.setNextFocusLeftId(left.getId());
                previous = row;
            }
            authorization.setNextFocusUpId(left.getId());
            permission.setNextFocusUpId(previous.getId());
            return;
        }
        if (settings) {
            View selectedLanguage = englishLanguage;
            String language = AppLanguage.preference(activity);
            if (AppLanguage.SYSTEM.equals(language)) selectedLanguage = systemLanguage;
            else if (AppLanguage.CHINESE.equals(language)) selectedLanguage = chineseLanguage;
            overviewTab.setNextFocusDownId(selectedLanguage.getId());
            settingsTab.setNextFocusDownId(selectedLanguage.getId());
            for (View choice : new View[]{systemLanguage, chineseLanguage, englishLanguage}) {
                choice.setNextFocusUpId(settingsTab.getId());
                choice.setNextFocusDownId(accessibility.getId());
            }
            linkHorizontal(englishLanguage, repository);
            linkHorizontal(accessibility, license);
            repository.setNextFocusLeftId(englishLanguage.getId());
            repository.setNextFocusUpId(settingsTab.getId());
            linkHorizontal(cdnGeoIp, notices);
            logsEntry.setNextFocusRightId(notices.getId());
            accessibility.setNextFocusUpId(selectedLanguage.getId());
            linkVertical(accessibility, cdnGeoIp);
            linkVertical(cdnGeoIp, logsEntry);
            logsEntry.setNextFocusDownId(id(leftFooter));
            linkVertical(repository, license);
            linkVertical(license, notices);
            notices.setNextFocusDownId(id(rightFooter));
            authorization.setNextFocusUpId(logsEntry.getId());
            permission.setNextFocusUpId(notices.getId());
            return;
        }
        View first = service.isEnabled() ? service : leftFooter != null ? leftFooter : overviewTab;
        View right = hud.isEnabled() ? hud : first;
        overviewTab.setNextFocusDownId(first.getId());
        settingsTab.setNextFocusDownId(right.getId());
        service.setNextFocusUpId(overviewTab.getId());
        service.setNextFocusDownId(id(leftFooter));
        service.setNextFocusRightId(id(hud.isEnabled() ? hud : null));
        hud.setNextFocusUpId(settingsTab.getId());
        hud.setNextFocusLeftId(id(service.isEnabled() ? service : null));
        hud.setNextFocusDownId(id(rightFooter));
        authorization.setNextFocusUpId(first == authorization ? overviewTab.getId() : first.getId());
        permission.setNextFocusUpId(right == permission ? settingsTab.getId() : right.getId());
    }

    private final class SwitchRow extends FrameLayout {
        final TextView label;
        final Toggle toggle;
        boolean checked;

        SwitchRow(FrameLayout card, String tag, int x, int y, int width, int height, Runnable action) {
            super(card.getContext());
            setClipChildren(false);
            setBackground(controlBackground(24, false, false, false));
            label = text(this, "", 16, 0, width - 128, height, 28, 560, INK);
            toggle = new Toggle(getContext());
            place(this, toggle, width - 92, (height - 44) / 2, 76, 44);
            focusable(this, tag, action);
            place(card, this, x, y, width, height);
        }

        void setChecked(boolean checked) {
            if (this.checked != checked) {
                this.checked = checked;
                toggle.invalidate();
            }
        }

        @Override public CharSequence getAccessibilityClassName() { return "android.widget.Switch"; }
        @Override public void onInitializeAccessibilityNodeInfo(AccessibilityNodeInfo info) {
            super.onInitializeAccessibilityNodeInfo(info);
            info.setCheckable(true);
            info.setChecked(checked);
        }

        private final class Toggle extends View {
            private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
            Toggle(Context context) { super(context); }
            @Override protected void onDraw(Canvas c) {
                super.onDraw(c);
                c.save();
                c.scale(getWidth() / 76f, getHeight() / 44f);
                paint.setColor(checked ? 0xFF5A9E77 : 0xFF494B53);
                c.drawRoundRect(0, 0, 76, 44, 22, 22, paint);
                paint.setColor(0xFF777980);
                paint.setStyle(Paint.Style.STROKE);
                paint.setStrokeWidth(1);
                c.drawRoundRect(0.5f, 0.5f, 75.5f, 43.5f, 22, 22, paint);
                paint.setStyle(Paint.Style.FILL);
                paint.setColor(checked ? 0xFFF5F7F6 : 0xFFE6E6ED);
                c.drawCircle(checked ? 54 : 22, 22, 17, paint);
                c.restore();
            }
        }
    }

    private void glyph(FrameLayout parent, String kind, int x, int y, int size) {
        View view = new View(getContext()) {
            private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
            @Override protected void onDraw(Canvas canvas) {
                canvas.save();
                canvas.scale(getWidth() / 67f, getHeight() / 67f);
                p.setColor(0xFFE4E4EA);
                p.setStyle(Paint.Style.FILL);
                if (kind.equals("brand") || kind.equals("bars")) {
                    int[] heights = kind.equals("brand") ? new int[]{14, 27, 39, 23, 12} : new int[]{14, 31, 21, 13};
                    float left = 33.5f - (heights.length * 9 - 4) / 2f;
                    for (int h : heights) {
                        canvas.drawRoundRect(left, (67 - h) / 2f, left + 5, (67 + h) / 2f, 2.5f, 2.5f, p);
                        left += 9;
                    }
                } else if (kind.equals("screen")) {
                    p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(3);
                    canvas.drawRoundRect(17, 19, 50, 42, 5, 5, p);
                    canvas.drawLine(25, 49, 42, 49, p);
                } else if (kind.equals("record")) {
                    p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(2);
                    canvas.drawCircle(33.5f, 33.5f, 13, p);
                    p.setStyle(Paint.Style.FILL);
                    canvas.drawCircle(33.5f, 33.5f, 5.5f, p);
                } else if (kind.equals("file")) {
                    p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(2.5f);
                    canvas.drawRoundRect(14, 8, 53, 59, 6, 6, p);
                    canvas.drawLine(23, 27, 44, 27, p);
                    canvas.drawLine(23, 37, 44, 37, p);
                } else {
                    p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(2);
                    canvas.drawCircle(33.5f, 33.5f, 16, p);
                    canvas.drawOval(new RectF(25, 17.5f, 42, 49.5f), p);
                    canvas.drawLine(17.5f, 33.5f, 49.5f, 33.5f, p);
                }
                canvas.restore();
            }
        };
        if (!kind.equals("file")) view.setBackground(gradient(kind.equals("brand") ? 17 : 21, 0xFF5B5C63, 0xFF46474E, 0xFF303138));
        place(parent, view, x, y, size, size);
    }
}
