package com.atvdiagnostics;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.ActivityNotFoundException;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.net.Uri;
import android.os.Bundle;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.provider.MediaStore;
import android.provider.Settings;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.widget.FrameLayout;
import android.widget.ArrayAdapter;
import android.widget.Toast;


import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.security.GeneralSecurityException;
import java.util.List;

public final class MainActivity extends Activity {
    private static final int EXPORT_REQUEST = 31;
    private FrameLayout root;
    private DashboardView dashboard;
    private boolean settingsPage, commandPending;
    private static boolean exporting;
    private File exportFile;
    private LocalAdbGrant localAuthorization;
    private AlertDialog authorizationDialog;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable update = new Runnable() {
        @Override public void run() {
            refresh();
            handler.postDelayed(this, 1000);
        }
    };

    @Override protected void attachBaseContext(Context base) {
        super.attachBaseContext(AppLanguage.localized(base));
    }

    @Override public void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        OverlayService.initializePreference(this);
        String focus = "overview";
        if (savedInstanceState != null) {
            settingsPage = savedInstanceState.getBoolean("settings_page");
            focus = savedInstanceState.getString("focus", settingsPage ? "settings" : "overview");
            String file = savedInstanceState.getString("export_file");
            if (file != null) exportFile = new File(file);
        }
        getWindow().setFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN,
            WindowManager.LayoutParams.FLAG_FULLSCREEN);
        getWindow().setDecorFitsSystemWindows(false);
        WindowManager.LayoutParams window = getWindow().getAttributes();
        window.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS;
        getWindow().setAttributes(window);
        root = new FrameLayout(this);
        root.setBackgroundColor(0xFF08090B);
        setContentView(root);
        root.post(this::hideSystemBars);
        final String initialFocus = focus;
        root.addOnLayoutChangeListener((v, left, top, right, bottom, oldLeft, oldTop, oldRight, oldBottom) -> {
            if (right - left <= 0 || bottom - top <= 0) return;
            if (dashboard == null || right - left != oldRight - oldLeft || bottom - top != oldBottom - oldTop)
                root.post(() -> buildPage(dashboard == null ? initialFocus : focusedTag()));
        });
    }

    @Override public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus) hideSystemBars();
    }

    private void hideSystemBars() {
        WindowInsetsController insets = getWindow().getDecorView().getWindowInsetsController();
        if (insets != null) {
            insets.hide(WindowInsets.Type.systemBars());
            insets.setSystemBarsBehavior(WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
        }
    }

    private String focusedTag() {
        View focus = getCurrentFocus();
        return focus != null && focus.getTag() instanceof String ? (String) focus.getTag()
            : settingsPage ? "settings" : "overview";
    }

    private void buildPage(String focus) {
        if (root.getWidth() == 0 || root.getHeight() == 0) return;
        float scale = Math.min(root.getWidth() / 1920f, root.getHeight() / 1080f);
        DashboardView next = new DashboardView(this, scale, settingsPage);
        root.removeAllViews();
        dashboard = next;
        root.addView(next, new FrameLayout.LayoutParams(
            Math.round(1920 * scale), Math.round(1080 * scale), Gravity.CENTER));
        refresh();
        View target = next.findViewWithTag(focus);
        if (target == null || !target.isFocusable() || target.getVisibility() != View.VISIBLE)
            target = next.findViewWithTag(settingsPage ? "settings" : "overview");
        target.requestFocus();
    }

    void showPage(boolean settings, String focus) {
        if (settingsPage == settings) return;
        settingsPage = settings;
        buildPage(focus);
    }

    @Override public void onBackPressed() {
        if (settingsPage) showPage(false, "overview");
        else super.onBackPressed();
    }

    private SessionLog sessions() { return OverlayService.sessions(this); }

    @Override public void onResume() {
        super.onResume();
        refresh();
        handler.removeCallbacks(update);
        handler.postDelayed(update, 1000);
    }

    @Override public void onPause() {
        handler.removeCallbacks(update);
        super.onPause();
    }

    @Override public void onDestroy() {
        cancelLocalAuthorization();
        handler.removeCallbacksAndMessages(null);
        super.onDestroy();
    }

    @Override protected void onSaveInstanceState(Bundle state) {
        super.onSaveInstanceState(state);
        state.putBoolean("settings_page", settingsPage);
        state.putString("focus", focusedTag());
        if (exportFile != null) state.putString("export_file", exportFile.getAbsolutePath());
    }

    private void refresh() {
        if (dashboard == null || isDestroyed()) return;
        boolean logs = checkSelfPermission(Manifest.permission.READ_LOGS) == PackageManager.PERMISSION_GRANTED;
        dashboard.refresh(logs, Settings.canDrawOverlays(this), OverlayService.isRunning(),
            OverlayService.isHudVisible(), DisplayKeyService.isEnabled(this), sessions(), exporting);
    }

    void toggleService() {
        command(OverlayService.isRunning() ? OverlayService.ACTION_SERVICE_STOP : OverlayService.ACTION_SERVICE_START);
    }

    void toggleHud() {
        if (OverlayService.isRunning() && Settings.canDrawOverlays(this))
            command(OverlayService.isHudVisible() ? OverlayService.ACTION_HIDE : OverlayService.ACTION_SHOW);
    }

    void toggleRecording() {
        if (OverlayService.isRunning()) command(sessions().active()
            ? OverlayService.ACTION_RECORD_STOP : OverlayService.ACTION_RECORD_START);
    }

    private void command(String action) {
        if (commandPending) return;
        try {
            commandPending = true;
            startForegroundService(new Intent(this, OverlayService.class).setAction(action));
            handler.postDelayed(() -> { commandPending = false; refresh(); }, 300);
        } catch (IllegalStateException | SecurityException e) {
            commandPending = false;
            toast(getString(R.string.service_unavailable));
        }
    }

    void openOverlayPermission() {
        openSettings(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:" + getPackageName())));
    }

    void openLogAuthorization() {
        if (checkSelfPermission(Manifest.permission.READ_LOGS) == PackageManager.PERMISSION_GRANTED) {
            refresh();
            return;
        }
        if (localAuthorization != null) return;
        new AlertDialog.Builder(this).setTitle(R.string.adb_authorization_title)
            .setMessage(R.string.adb_authorization_description)
            .setNeutralButton(R.string.adb_developer_options, (dialog, which) ->
                openSettings(new Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS)))
            .setNegativeButton(R.string.cancel, null)
            .setPositiveButton(R.string.adb_authorize, (dialog, which) -> startLocalAuthorization())
            .show();
    }

    private void startLocalAuthorization() {
        LocalAdbGrant grant = new LocalAdbGrant();
        localAuthorization = grant;
        authorizationDialog = new AlertDialog.Builder(this)
            .setTitle(R.string.adb_wait_title)
            .setMessage(R.string.adb_wait_message)
            .setNegativeButton(R.string.cancel, (dialog, which) -> cancelLocalAuthorization())
            .setOnCancelListener(dialog -> cancelLocalAuthorization())
            .create();
        authorizationDialog.setCanceledOnTouchOutside(false);
        authorizationDialog.show();
        new Thread(() -> {
            try {
                grant.grant();
            } catch (IOException | GeneralSecurityException | RuntimeException e) {
                android.util.Log.i("ATVDiagnostics", "Local authorization ended: " + e.getClass().getSimpleName()
                    + (e.getMessage() == null ? "" : " (" + e.getMessage() + ")"));
            }
            runOnUiThread(() -> {
                if (localAuthorization != grant || isDestroyed()) return;
                localAuthorization = null;
                if (authorizationDialog != null) authorizationDialog.dismiss();
                authorizationDialog = null;
                refresh();
                if (checkSelfPermission(Manifest.permission.READ_LOGS) == PackageManager.PERMISSION_GRANTED)
                    toast(getString(R.string.adb_success));
                else showText(getString(R.string.adb_failed_title), getString(R.string.adb_failed_message));
            });
        }, "local-adb-grant").start();
    }

    private void cancelLocalAuthorization() {
        LocalAdbGrant grant = localAuthorization;
        localAuthorization = null;
        if (grant != null) grant.cancel();
        if (authorizationDialog != null) authorizationDialog.dismiss();
        authorizationDialog = null;
    }

    void openAccessibility() { openSettings(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)); }

    void selectLanguage(String language) {
        if (language.equals(AppLanguage.preference(this))) return;
        AppLanguage.select(this, language);
        recreate();
    }

    String version() {
        try { return getPackageManager().getPackageInfo(getPackageName(), 0).versionName; }
        catch (PackageManager.NameNotFoundException e) { throw new IllegalStateException(e); }
    }

    void openRepository() {
        try { startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(DashboardView.REPOSITORY))); }
        catch (ActivityNotFoundException e) {
            showText("GitHub", DashboardView.REPOSITORY);
        }
    }

    void showProjectLicense() {
        showLicense("MIT", "ATV-Diagnostics.txt");
    }

    void showThirdParty() {
        String[] names = {"tv-overlay-clock · MIT", "LogcatReader · MIT", "BRAVIA Key Remap · MIT"};
        String[] files = {"tv-overlay-clock.txt", "LogcatReader.txt", "BRAVIA-Key-Remap.txt"};
        new AlertDialog.Builder(this).setTitle(R.string.third_party)
            .setItems(names, (dialog, which) -> showLicense(names[which], files[which]))
            .setNegativeButton(R.string.close, null).show();
    }

    private void showLicense(String title, String file) {
        try (InputStream input = getAssets().open("licenses/" + file);
             ByteArrayOutputStream output = new ByteArrayOutputStream()) {
            byte[] buffer = new byte[4096];
            int count;
            while ((count = input.read(buffer)) != -1) output.write(buffer, 0, count);
            showText(title, output.toString("UTF-8"));
        } catch (IOException e) {
            toast(e.getClass().getSimpleName());
        }
    }

    private void showText(String title, String text) {
        new AlertDialog.Builder(this).setTitle(title).setMessage(text)
            .setPositiveButton(R.string.close, null).show();
    }

    private void openSettings(Intent intent) {
        try { startActivity(intent); }
        catch (ActivityNotFoundException | SecurityException e) {
            toast(getString(R.string.settings_unavailable));
        }
    }

    void chooseExport() {
        File file = sessions().latest();
        if (file == null || exporting || exportFile != null) return;
        Intent document = LogExport.documentIntent(file);
        Intent share = LogExport.shareIntent(LogExport.uri(file));
        List<ResolveInfo> documents = LogExport.handlers(this, document);
        List<ResolveInfo> receivers = LogExport.handlers(this, share);
        boolean[] enabled = {true, !documents.isEmpty(), !receivers.isEmpty()};
        String[] labels = {
            getString(R.string.save_downloads),
            exportLabel(R.string.choose_destination, R.string.no_document_picker, enabled[1]),
            exportLabel(R.string.export_via_app, R.string.no_export_app, enabled[2])
        };
        ArrayAdapter<String> adapter = new ArrayAdapter<String>(this,
                android.R.layout.simple_list_item_1, labels) {
            @Override public boolean areAllItemsEnabled() { return false; }
            @Override public boolean isEnabled(int position) { return enabled[position]; }
            @Override public View getView(int position, View convertView, ViewGroup parent) {
                View view = super.getView(position, convertView, parent);
                view.setEnabled(enabled[position]);
                view.setAlpha(enabled[position] ? 1f : .5f);
                return view;
            }
        };
        new AlertDialog.Builder(this).setTitle(R.string.export_logs)
            .setAdapter(adapter, (dialog, which) -> {
                if (!enabled[which]) return;
                if (which == 0) exportToDownloads(file);
                else if (which == 1) chooseHandler(file, document, documents, true);
                else chooseHandler(file, share, receivers, false);
            }).show();
    }

    private String exportLabel(int title, int reason, boolean enabled) {
        return enabled ? getString(title) : getString(title) + "\n" + getString(reason);
    }

    private void chooseHandler(File file, Intent intent, List<ResolveInfo> handlers, boolean document) {
        if (document && handlers.size() == 1) {
            launchExport(file, intent, handlers.get(0), true);
            return;
        }
        CharSequence[] labels = new CharSequence[handlers.size()];
        for (int i = 0; i < labels.length; i++) {
            ResolveInfo info = handlers.get(i);
            labels[i] = info.loadLabel(getPackageManager()) + "\n" + info.activityInfo.packageName;
        }
        new AlertDialog.Builder(this)
            .setTitle(document ? R.string.choose_destination : R.string.choose_export_app)
            .setItems(labels, (dialog, which) -> launchExport(file, intent, handlers.get(which), document))
            .show();
    }

    private void launchExport(File file, Intent intent, ResolveInfo handler, boolean document) {
        try {
            intent.setComponent(LogExport.component(handler));
            if (document) {
                exportFile = file;
                startActivityForResult(intent, EXPORT_REQUEST);
            } else {
                LogExport.resolve(new File(getFilesDir(), "sessions"), LogExport.uri(file));
                startActivity(intent);
            }
        } catch (IOException | RuntimeException e) {
            if (document) exportFile = null;
            toast(getString(R.string.export_failed));
        }
    }

    @Override protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        if (request != EXPORT_REQUEST) return;
        File file = exportFile;
        exportFile = null;
        if (result != RESULT_OK || file == null) return;
        Uri destination = LogExport.destination(result, data);
        if (destination == null) toast(getString(R.string.export_failed));
        else export(file, destination, false);
    }

    private void exportToDownloads(File file) {
        ContentValues values = new ContentValues();
        values.put(MediaStore.Downloads.DISPLAY_NAME, LogExport.displayName(file));
        values.put(MediaStore.Downloads.MIME_TYPE, LogExport.MIME);
        values.put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/ATV-Diagnostics");
        values.put(MediaStore.Downloads.IS_PENDING, 1);
        try {
            Uri destination = getContentResolver().insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values);
            if (destination == null) throw new IOException("Cannot create file");
            export(file, destination, true);
        } catch (IOException | RuntimeException e) {
            toast(getString(R.string.export_failed));
        }
    }

    private void export(File file, Uri destination, boolean downloads) {
        exporting = true;
        refresh();
        new Thread(() -> {
            boolean success = false;
            try {
                try (FileInputStream input = new FileInputStream(file);
                     OutputStream output = getContentResolver().openOutputStream(destination, "w")) {
                    LogExport.copy(input, output);
                }
                if (downloads) {
                    ContentValues values = new ContentValues();
                    values.put(MediaStore.Downloads.IS_PENDING, 0);
                    if (getContentResolver().update(destination, values, null, null) == 0)
                        throw new IOException("Cannot publish export");
                }
                success = true;
            } catch (IOException | RuntimeException e) {
                if (downloads) {
                    try { getContentResolver().delete(destination, null, null); }
                    catch (RuntimeException ignored) { }
                }
            }
            boolean done = success;
            runOnUiThread(() -> {
                exporting = false;
                refresh();
                toast(AppLanguage.localized(this).getString(done
                    ? downloads ? R.string.export_downloaded : R.string.export_done : R.string.export_failed));
            });
        }, "session-export").start();
    }

    private void toast(String text) { Toast.makeText(this, text, Toast.LENGTH_LONG).show(); }
}
