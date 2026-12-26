package com.atvdiagnostics;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.TextUtils;
import android.text.style.ForegroundColorSpan;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.TextView;


import java.io.File;
import java.util.Locale;

/** Native 16:9 dashboard. Coordinates and type sizes follow the 1920 x 1080 reference. */
final class DashboardView extends FrameLayout {
    static final String REPOSITORY = "https://github.com/aud-sin/ATV-Diagnostics";
    private static final int INK = 0xFFF5F5F7, MUTED = 0xFFA8A9AF, MINT = 0xFF83D8A8;
    private static final int LINE = 0xFF46464D, RED = 0xFFFF8F93;
    private static final int LEFT = 921, RIGHT = 784, CARD_HEIGHT = 684;
    private final MainActivity activity;
    private final float scale;
    private final boolean settings;
    private Button overviewTab, settingsTab, authorization, permission, record, export, accessibility, repository, license, notices;
    private Button systemLanguage, chineseLanguage, englishLanguage;
    private SwitchRow service, hud;
    private TextView shortcut, recordStatus, recentDate, recentMeta, footer;

    DashboardView(MainActivity activity, float scale, boolean settings) {
        super(activity);
        this.activity = activity;
        this.scale = scale;
        this.settings = settings;
        setClipChildren(false);
        setClipToPadding(false);
        setBackground(gradient(0, 0, new int[]{0xFF1B1C21, 0xFF0C0D10, 0xFF090A0D}));
        header();
        if (settings) settingsPage();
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
        text(this, s(settings ? R.string.settings : R.string.dashboard), 94, 191, 1732, 65, 46, 620, INK);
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
        FrameLayout serviceCard = card(94, 279, LEFT, 274);
        heading(serviceCard, "bars", R.string.service, R.string.service_desc, LEFT, 52);
        service = new SwitchRow(serviceCard, "service", 24, 161, LEFT - 48, 83,
            () -> activity.toggleService());
        type(service.label, 24, 400, MUTED);

        FrameLayout hudCard = card(94, 578, LEFT, 385);
        heading(hudCard, "screen", R.string.hud, R.string.hud_desc, LEFT, 56);
        hud = new SwitchRow(hudCard, "hud", 24, 162, LEFT - 48, 83, () -> activity.toggleHud());
        hud.label.setText(s(R.string.show_hud));
        hud.setContentDescription(s(R.string.show_hud));
        rule(hudCard, LEFT, 262);
        text(hudCard, s(R.string.key_status), 40, 285, 520, 53, 25, 500, MUTED);
        shortcut = text(hudCard, "", 555, 285, LEFT - 595, 53, 24, 400, MUTED);
        shortcut.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);

        FrameLayout recording = card(1042, 279, RIGHT, CARD_HEIGHT);
        heading(recording, "record", R.string.sessions, R.string.sessions_desc, RIGHT, 40);
        recordStatus = text(recording, "", 40, 142, RIGHT - 80, 66, 27, 400, MUTED);
        record = button(recording, "record", "", 40, 218, RIGHT - 80, 78, 27, 25,
            true, false, true, () -> activity.toggleRecording());
        rule(recording, RIGHT, 409);
        text(recording, s(R.string.recent_session), 40, 429, RIGHT - 80, 38, 23, 400, MUTED);
        recentDate = text(recording, "", 40, 470, RIGHT - 80, 45, 31, 550, INK);
        recentMeta = text(recording, "", 40, 518, RIGHT - 80, 41, 24, 400, MUTED);
        export = button(recording, "export", "↓  " + s(R.string.export_logs), 40, 566, RIGHT - 80, 78,
            27, 25, false, false, true, activity::chooseExport);
    }

    private void settingsPage() {
        FrameLayout prefs = card(94, 279, LEFT, CARD_HEIGHT);
        glyph(prefs, "globe", 40, 35, 67);
        text(prefs, s(R.string.preferences), 130, 35, LEFT - 170, 67, 34, 650, INK);
        text(prefs, s(R.string.language), 40, 137, LEFT - 80, 43, 29, 590, INK);
        FrameLayout segment = panel(prefs, 40, 195, LEFT - 80, 87, 23, 0xFF1D1E22, 0xFF18191D);
        String language = AppLanguage.preference(activity);
        systemLanguage = button(segment, "system", s(R.string.system), 8, 8, 268, 71, 24, 17,
            false, AppLanguage.SYSTEM.equals(language), false, () -> activity.selectLanguage(AppLanguage.SYSTEM));
        chineseLanguage = button(segment, "zh", "简体中文", 286, 8, 268, 71, 24, 17,
            false, AppLanguage.CHINESE.equals(language), false, () -> activity.selectLanguage(AppLanguage.CHINESE));
        englishLanguage = button(segment, "en", "English", 564, 8, 269, 71, 24, 17,
            false, AppLanguage.ENGLISH.equals(language), false, () -> activity.selectLanguage(AppLanguage.ENGLISH));
        linkHorizontal(systemLanguage, chineseLanguage);
        linkHorizontal(chineseLanguage, englishLanguage);
        text(prefs, s(R.string.language_desc), 40, 292, LEFT - 80, 64, 23, 400, MUTED);
        rule(prefs, LEFT, 380);
        // The whole settings row is a single focusable native button.
        accessibility = button(prefs, "accessibility", "", 24, 399, LEFT - 48, 127, 25, 22,
            false, false, false, activity::openAccessibility);
        accessibility.setGravity(Gravity.START | Gravity.TOP);
        text(prefs, s(R.string.key_settings), 40, 411, 570, 47, 29, 590, INK);
        text(prefs, s(R.string.access_desc), 40, 460, 570, 55, 23, 400, MUTED);
        shortcut = text(prefs, "", 618, 415, LEFT - 660, 80, 23, 400, MUTED);
        shortcut.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
        // Keep text above the focus surface while leaving the button as the only focus target.
        accessibility.setOnFocusChangeListener((v, focused) -> {
            v.animate().scaleX(focused ? 1.015f : 1f).scaleY(focused ? 1.015f : 1f).setDuration(150).start();
        });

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
        boolean authorizationFocused = authorization.hasFocus();
        setText(footer, state(s(logs ? R.string.permission : R.string.log_missing), logs ? MINT : RED));
        int authorizationVisibility = logs ? GONE : VISIBLE;
        if (authorization.getVisibility() != authorizationVisibility) authorization.setVisibility(authorizationVisibility);
        int permissionVisibility = overlayAllowed ? GONE : VISIBLE;
        if (permission.getVisibility() != permissionVisibility) permission.setVisibility(permissionVisibility);
        setText(shortcut, state(s(keyEnabled ? R.string.enabled : R.string.disabled) + (settings ? "  ›" : ""),
            keyEnabled ? MINT : MUTED));
        if (settings) {
            describe(accessibility, s(R.string.key_settings) + " " + s(keyEnabled ? R.string.enabled : R.string.disabled));
        } else {
            setText(service.label, state(s(running ? R.string.running : R.string.stopped), running ? MINT : MUTED));
            service.setChecked(running);
            describe(service, s(R.string.service) + " " + s(running ? R.string.running : R.string.stopped));
            enabled(service, running || logs);
            hud.setChecked(running && overlayAllowed && hudEnabled);
            enabled(hud, running && overlayAllowed);
            boolean active = session.active();
            String label = s(active ? R.string.recording : R.string.idle);
            if (active) label += " · " + SessionPresentation.duration(session.durationMs());
            if (session.error() != null) label += " · " + getContext().getString(R.string.file_error, session.error());
            setText(recordStatus, state(label, active ? RED : MUTED));
            setText(record, (active ? "■  " : "○  ") + s(active ? R.string.stop_recording : R.string.start_recording));
            enabled(record, running);
            File last = session.latest();
            setText(recentDate, last == null ? s(R.string.no_session) : SessionPresentation.date(last, locale()));
            setText(recentMeta, last == null ? "" : SessionPresentation.size(last.length(), locale()) + " · "
                + s(last.getName().endsWith(".interrupted.jsonl") ? R.string.interrupted : R.string.saved));
            int color = last == null || last.getName().endsWith(".interrupted.jsonl") ? MUTED : 0xFF9FD7B4;
            if (recentMeta.getCurrentTextColor() != color) recentMeta.setTextColor(color);
            enabled(export, last != null && !exporting);
        }
        updateNavigation();
        if (logs && authorizationFocused) (settings ? settingsTab : service).requestFocus();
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

    private void updateNavigation() {
        boolean authorize = authorization.isShown();
        boolean overlayPermission = permission.isShown();
        int leftFooter = authorize ? authorization.getId() : overlayPermission ? permission.getId() : View.NO_ID;
        int rightFooter = overlayPermission ? permission.getId() : authorize ? authorization.getId() : View.NO_ID;
        authorization.setNextFocusRightId(overlayPermission ? permission.getId() : View.NO_ID);
        permission.setNextFocusLeftId(authorize ? authorization.getId() : View.NO_ID);
        if (settings) {
            View selected = englishLanguage;
            String language = AppLanguage.preference(activity);
            if (AppLanguage.SYSTEM.equals(language)) selected = systemLanguage;
            else if (AppLanguage.CHINESE.equals(language)) selected = chineseLanguage;
            overviewTab.setNextFocusDownId(selected.getId());
            settingsTab.setNextFocusDownId(selected.getId());
            for (View choice : new View[]{systemLanguage, chineseLanguage, englishLanguage}) {
                choice.setNextFocusUpId(settingsTab.getId());
                choice.setNextFocusDownId(accessibility.getId());
            }
            linkHorizontal(englishLanguage, repository);
            linkHorizontal(accessibility, license);
            repository.setNextFocusLeftId(englishLanguage.getId());
            repository.setNextFocusUpId(settingsTab.getId());
            notices.setNextFocusLeftId(accessibility.getId());
            accessibility.setNextFocusUpId(selected.getId());
            accessibility.setNextFocusDownId(leftFooter);
            linkVertical(repository, license);
            linkVertical(license, notices);
            notices.setNextFocusDownId(rightFooter);
            authorization.setNextFocusUpId(accessibility.getId());
            permission.setNextFocusUpId(notices.getId());
            return;
        }
        View first = service.isEnabled() ? service : authorize ? authorization
            : export.isEnabled() ? export : overlayPermission ? permission : overviewTab;
        View right = record.isEnabled() ? record : export.isEnabled() ? export : overlayPermission ? permission : first;
        View leftBottom = hud.isEnabled() ? hud : first;
        overviewTab.setNextFocusDownId(first.getId());
        settingsTab.setNextFocusDownId(right.getId());
        service.setNextFocusUpId(overviewTab.getId());
        service.setNextFocusDownId(hud.isEnabled() ? hud.getId() : leftFooter);
        hud.setNextFocusUpId(service.isEnabled() ? service.getId() : overviewTab.getId());
        service.setNextFocusRightId(right.getId());
        hud.setNextFocusRightId(export.isEnabled() ? export.getId() : right.getId());
        record.setNextFocusLeftId(first.getId());
        record.setNextFocusUpId(settingsTab.getId());
        record.setNextFocusDownId(export.isEnabled() ? export.getId() : rightFooter);
        export.setNextFocusLeftId(leftBottom.getId());
        export.setNextFocusUpId(record.isEnabled() ? record.getId() : settingsTab.getId());
        export.setNextFocusDownId(rightFooter);
        hud.setNextFocusDownId(leftFooter);
        authorization.setNextFocusUpId(hud.isEnabled() ? hud.getId() : service.isEnabled() ? service.getId() : overviewTab.getId());
        permission.setNextFocusUpId(export.isEnabled() ? export.getId() : record.isEnabled() ? record.getId() : settingsTab.getId());
        if (authorize && !overlayPermission && export.isEnabled()) authorization.setNextFocusRightId(export.getId());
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
                } else {
                    p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(2);
                    canvas.drawCircle(33.5f, 33.5f, 16, p);
                    canvas.drawOval(new RectF(25, 17.5f, 42, 49.5f), p);
                    canvas.drawLine(17.5f, 33.5f, 49.5f, 33.5f, p);
                }
                canvas.restore();
            }
        };
        view.setBackground(gradient(kind.equals("brand") ? 17 : 21, 0xFF5B5C63, 0xFF46474E, 0xFF303138));
        place(parent, view, x, y, size, size);
    }
}
