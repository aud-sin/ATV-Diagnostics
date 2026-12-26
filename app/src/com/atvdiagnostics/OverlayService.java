package com.atvdiagnostics;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ObjectAnimator;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.graphics.PixelFormat;
import android.media.MediaCodecInfo;
import android.media.MediaCodecList;
import android.net.TrafficStats;
import android.net.ConnectivityManager;
import android.net.NetworkCapabilities;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.LocaleList;
import android.os.SystemClock;
import android.os.Build;
import android.provider.Settings;
import android.util.Log;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.view.animation.PathInterpolator;


import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

// WindowManager/foreground-service pattern adapted from tv-overlay-clock (MIT).
// ProcessBuilder/stream lifecycle adapted from LogcatReader (MIT).
// See assets/licenses for the original copyright and permission notices.
public final class OverlayService extends Service {
    private static final String TAG = "ATVDiagnostics";
    private static final String CHANNEL = "crop_overlay";
    public static final String ACTION_TOGGLE = "com.atvdiagnostics.action.TOGGLE_OVERLAY";
    private static final String ACTION_PREPARE = "com.atvdiagnostics.action.PREPARE_OVERLAY";
    static final String ACTION_KEY_TOGGLE = "com.atvdiagnostics.action.DISPLAY_KEY_TOGGLE";
    static final String ACTION_KEY_PREPARE = "com.atvdiagnostics.action.DISPLAY_KEY_PREPARE";
    static final String ACTION_RECORD_START = "com.atvdiagnostics.action.RECORD_START";
    static final String ACTION_RECORD_STOP = "com.atvdiagnostics.action.RECORD_STOP";
    static final String ACTION_SHOW = "com.atvdiagnostics.action.SHOW_OVERLAY";
    static final String ACTION_HIDE = "com.atvdiagnostics.action.HIDE_OVERLAY";
    static final String ACTION_SERVICE_START = "com.atvdiagnostics.action.START_DIAGNOSTICS";
    static final String ACTION_SERVICE_STOP = "com.atvdiagnostics.action.STOP_DIAGNOSTICS";
    private static boolean serviceRunning;
    private static boolean hudVisible;
    private static SessionLog sessionLog;
    private final Object collectionLock = new Object();
    private PhysicalNetwork physicalNetwork;
    private ConnectivityManager connectivity;
    private CdnConnectionState cdn;
    private CdnSettings cdnSettings;
    private GeoIpResolver geoIp;
    private FreeIpApiClient geoIpClient;
    private CdnPopMappings popMappings;
    private volatile CdnNetwork cdnNetwork;
    private CdnConnectionState.Observation cdnObservation;
    private CdnEvidence.Location cdnLocation;
    private long cdnRevision = -1;
    private final SharedPreferences.OnSharedPreferenceChangeListener cdnConsent = (preferences, key) -> {
        if (!CdnSettings.KEY.equals(key)) return;
        synchronized (collectionLock) {
            if (!this.running || geoIp == null) return;
            geoIp.consent(cdnSettings.enabled());
            updateCdn(System.currentTimeMillis());
        }
        render();
    };
    private final ConnectivityManager.NetworkCallback cdnNetworkCallback = new ConnectivityManager.NetworkCallback() {
        @Override public void onAvailable(android.net.Network network) { networkChanged(); }
        @Override public void onLost(android.net.Network network) { networkChanged(); }
        @Override public void onCapabilitiesChanged(android.net.Network network, NetworkCapabilities capabilities) { networkChanged(); }
        @Override public void onLinkPropertiesChanged(android.net.Network network, android.net.LinkProperties properties) { networkChanged(); }
    };
    private boolean cdnCallbackRegistered;
    private int connection = R.string.hud_connection_unknown;
    private long nextSample;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private WindowManager windowManager;
    private WindowManager.LayoutParams overlayParams;
    private PlaybackHud view;
    private boolean attached;
    private boolean overlayTargetVisible;
    private ObjectAnimator visibilityAnimation;
    private final Runnable finishOverlayRemoval = () -> {
        if (!overlayTargetVisible && visibilityAnimation == null) removeOverlay();
    };
    // Let the zero-alpha window update reach the compositor before detaching it.
    private final Runnable waitForOverlayFrame = () -> {
        if (!overlayTargetVisible && visibilityAnimation == null && attached)
            view.postOnAnimation(finishOverlayRemoval);
    };
    private volatile CropState state;
    private final ReceiveRate receiveRate = new ReceiveRate();
    private long startTime;
    private volatile boolean running;
    private boolean shuttingDown;
    private Process process;
    private String lastRendered;
    private LocaleList notificationLocales;

    static boolean isRunning() { return serviceRunning; }

    static void initializePreference(Context context) {
        SharedPreferences preferences = context.getSharedPreferences("diagnostics", MODE_PRIVATE);
        if (!preferences.contains("enabled")) {
            // Preserve the shortcut of an upgraded installation. A new install
            // starts with the master switch off until explicitly enabled.
            boolean previousUse = context.getSharedPreferences("hud", MODE_PRIVATE).contains("visible")
                || DisplayKeyService.isEnabled(context);
            preferences.edit().putBoolean("enabled", previousUse).apply();
        }
    }

    static boolean allowsBackgroundStart(Context context) {
        initializePreference(context);
        return context.getSharedPreferences("diagnostics", MODE_PRIVATE).getBoolean("enabled", false);
    }

    private void setBackgroundStart(boolean enabled) {
        getSharedPreferences("diagnostics", MODE_PRIVATE).edit().putBoolean("enabled", enabled).apply();
    }

    static synchronized SessionLog sessions(android.content.Context context) {
        if (sessionLog == null) sessionLog = new SessionLog(
            new java.io.File(context.getFilesDir(), "sessions"),
            System::currentTimeMillis, SystemClock::elapsedRealtime);
        return sessionLog;
    }

    private final Runnable tick = new Runnable() {
        @Override public void run() {
            if (!running) return;
            receiveRate.sample(state.snapshot(System.currentTimeMillis()), TrafficStats.getTotalRxBytes(),
                SystemClock.elapsedRealtime());
            connection = connectionType();
            synchronized (collectionLock) {
                refreshCdnNetwork();
                updateCdn(System.currentTimeMillis());
                if (sessions(OverlayService.this).active() && SystemClock.elapsedRealtime() >= nextSample)
                    recordSample("periodic");
            }
            render();
            if (!AppLanguage.locales(OverlayService.this).equals(notificationLocales)) startForegroundNotification();
            if (running) handler.postDelayed(this, 1000);
        }
    };

    @Override public void onCreate() {
        super.onCreate();
        startForegroundNotification();
    }

    private boolean startCollection() {
        if (running) return true;
        if (shuttingDown) return false;
        try {
            int uid = getPackageManager().getPackageUid(CropState.PACKAGE, 0);
            if (checkSelfPermission(android.Manifest.permission.READ_LOGS) != PackageManager.PERMISSION_GRANTED)
                throw new SecurityException("log permission");
            startTime = System.currentTimeMillis();
            Map<String, String> decoderTypes = videoDecoderTypes();
            state = new CropState(uid, startTime, decoderTypes);
            physicalNetwork = new PhysicalNetwork(this);
            connectivity = getSystemService(ConnectivityManager.class);
            cdn = new CdnConnectionState(uid, startTime);
            cdnSettings = new CdnSettings(this);
            cdnNetwork = CdnNetwork.read(connectivity);
            geoIpClient = new FreeIpApiClient(url -> {
                CdnNetwork route = cdnNetwork;
                if (!route.equals(CdnNetwork.read(connectivity))) throw new IOException("network changed");
                return route.open(url);
            });
            geoIp = new GeoIpResolver(cdnSettings, geoIpClient, System::currentTimeMillis,
                SystemClock::elapsedRealtime, cdnSettings.enabled());
            popMappings = new CdnPopMappings(path -> {
                try (java.io.InputStream input = getAssets().open(path)) {
                    java.io.ByteArrayOutputStream output = new java.io.ByteArrayOutputStream();
                    byte[] buffer = new byte[4096];
                    int count;
                    while ((count = input.read(buffer)) != -1) output.write(buffer, 0, count);
                    return output.toString("UTF-8");
                }
            });
            cdnSettings.preferences().registerOnSharedPreferenceChangeListener(cdnConsent);
            try {
                connectivity.registerDefaultNetworkCallback(cdnNetworkCallback, handler);
                cdnCallbackRegistered = true;
            } catch (RuntimeException ignored) { /* The periodic sample also checks the network. */ }
            hudVisible = hudPreference(this);
            windowManager = getSystemService(WindowManager.class);
            view = new PlaybackHud(this, windowManager.getMaximumWindowMetrics().getBounds());
            running = true;
            serviceRunning = true;
            new Thread(() -> readLogcat(uid, decoderTypes), "crop-logcat").start();
            handler.post(tick);
            return true;
        } catch (PackageManager.NameNotFoundException | RuntimeException e) {
            Log.w(TAG, "Cannot start overlay: " + e.getClass().getSimpleName());
            stopSelf();
            return false;
        }
    }

    private void recordSample(String phase) {
        sessions(this).sample(phase, physicalNetwork.sample(), state.snapshot(System.currentTimeMillis()));
        nextSample = SystemClock.elapsedRealtime() + 5000;
    }

    private void startRecording() {
        if (sessions(this).active()) return;
        String version = null;
        String appleVersion = null;
        try {
            version = getPackageManager().getPackageInfo(getPackageName(), 0).versionName;
            appleVersion = getPackageManager().getPackageInfo(CropState.PACKAGE, 0).versionName;
        } catch (PackageManager.NameNotFoundException ignored) { }
        physicalNetwork.reset();
        sessions(this).start(SessionLog.json("app_version", version, "apple_tv_version", appleVersion,
            "android_api", Build.VERSION.SDK_INT, "manufacturer", Build.MANUFACTURER,
            "model", Build.MODEL, "device", Build.DEVICE), state.snapshot(System.currentTimeMillis()));
        if (sessions(this).active()) {
            recordSample("start");
            sessions(this).cdn("recording_started", cdnObservation, cdnLocation);
        }
    }

    private void networkChanged() {
        synchronized (collectionLock) {
            if (!running) return;
            refreshCdnNetwork();
            updateCdn(System.currentTimeMillis());
        }
        render();
    }

    private void refreshCdnNetwork() {
        CdnNetwork next = CdnNetwork.read(connectivity);
        if (!next.equals(cdnNetwork)) {
            cdnNetwork = next;
            cdn.clear(System.currentTimeMillis(), "network_changed");
            geoIp.invalidate();
        }
    }

    // Called under collectionLock. Only the resolver worker can perform HTTP.
    private void updateCdn(long now) {
        CdnConnectionState.Observation observation = cdn.observation(now);
        CdnEvidence.Location location = null;
        if (observation != null && observation.attribution.provider != null) {
            location = popMappings.resolve(observation.attribution.provider, observation.popCode, observation.verifiedPopDelivery);
        }
        // Require media-specific evidence and locally corroborated route eligibility.
        java.net.InetAddress target = location == null && observation != null && observation.attribution.provider != null
            && cdnNetwork.qualifies(observation) ? observation.remote : null;
        CdnEvidence.Location online = geoIp.resolve(target);
        if (location == null) location = popMappings.localize(online);
        if (cdnRevision != cdn.revision() || !java.util.Objects.equals(location, cdnLocation)) {
            String reason = cdnRevision != cdn.revision() ? cdn.reason() : "location_changed";
            cdnRevision = cdn.revision();
            cdnObservation = observation;
            cdnLocation = location;
            sessions(this).cdn(reason, observation, location);
        }
    }

    private Map<String, String> videoDecoderTypes() {
        Map<String, String> types = new HashMap<>();
        try {
            for (MediaCodecInfo codec : new MediaCodecList(MediaCodecList.ALL_CODECS).getCodecInfos()) {
                String[] supported = codec.getSupportedTypes();
                if (codec.isEncoder() || supported.length != 1 || !supported[0].startsWith("video/")) continue;
                types.put(codec.getName(), supported[0]);
            }
        } catch (RuntimeException e) {
            Log.w(TAG, "Cannot enumerate video codecs: " + e.getClass().getSimpleName());
        }
        return types;
    }

    private int connectionType() {
        // Describe the observed default connection; total RX remains device-wide.
        try {
            NetworkCapabilities caps = connectivity.getNetworkCapabilities(connectivity.getActiveNetwork());
            if (caps == null) return R.string.hud_connection_unknown;
            boolean wifi = caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI);
            boolean ethernet = caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET);
            if (caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) {
                if (wifi && !ethernet) return R.string.hud_wifi_vpn;
                if (ethernet && !wifi) return R.string.hud_ethernet_vpn;
                return R.string.hud_vpn;
            }
            if (wifi && ethernet) return R.string.hud_wifi_ethernet;
            if (wifi) return R.string.hud_wifi;
            if (ethernet) return R.string.hud_ethernet;
            if (caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR)) return R.string.hud_cellular;
        } catch (RuntimeException ignored) { }
        return R.string.hud_connection_unknown;
    }

    private void addOverlay() {
        WindowManager.LayoutParams params = new WindowManager.LayoutParams(
            view.px(HudStyle.WIDTH), WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
                | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN, PixelFormat.TRANSLUCENT);
        params.gravity = Gravity.TOP | Gravity.RIGHT;
        params.x = view.px(HudStyle.RIGHT);
        params.y = view.px(HudStyle.TOP);
        // Keep the overlay below Android 12's untrusted-touch obscuring limit.
        params.alpha = 0.8f;
        params.setTitle("ATV Playback Diagnostics");
        windowManager.addView(view, params);
        overlayParams = params;
        attached = true;
    }

    private void removeOverlay() {
        if (attached) {
            windowManager.removeView(view);
            attached = false;
            overlayParams = null;
        }
    }

    private void setWindowAlpha(float alpha) {
        if (overlayParams.alpha == alpha) return;
        float previous = overlayParams.alpha;
        overlayParams.alpha = alpha;
        try {
            windowManager.updateViewLayout(view, overlayParams);
        } catch (RuntimeException e) {
            overlayParams.alpha = previous;
            throw e;
        }
    }

    private void updateOverlayVisibility(boolean visible) {
        if (overlayTargetVisible == visible) return;
        overlayTargetVisible = visible;
        cancelVisibilityAnimation();

        if (visible && !attached) {
            view.setAlpha(0f);
            addOverlay();
        }
        if (!attached) return;
        if (visible) setWindowAlpha(0.8f);

        // Animate content alpha; the window obscuring alpha stays at or below 0.8.
        float currentAlpha = view.getAlpha();
        ObjectAnimator animation = ObjectAnimator.ofFloat(view, View.ALPHA,
            currentAlpha, visible ? 1f : 0f);
        animation.setDuration(HudStyle.fadeDuration(visible, currentAlpha));
        animation.setInterpolator(new PathInterpolator(0.42f, 0f, 0.58f, 1f));
        animation.addListener(new AnimatorListenerAdapter() {
            @Override public void onAnimationEnd(Animator ended) {
                if (visibilityAnimation != ended) return;
                visibilityAnimation = null;
                if (!overlayTargetVisible) {
                    // A completed View fade can briefly expose a stale opaque buffer
                    // when the TV's window compositor removes the overlay surface.
                    // Gate the surface at zero alpha before allowing that removal.
                    try {
                        setWindowAlpha(0f);
                        view.postOnAnimationDelayed(waitForOverlayFrame, 80);
                    } catch (RuntimeException e) {
                        Log.w(TAG, "HUD hide unavailable: " + e.getClass().getSimpleName());
                        removeOverlay();
                    }
                }
            }
        });
        visibilityAnimation = animation;
        animation.start();
    }

    private void cancelVisibilityAnimation() {
        if (view != null) {
            view.removeCallbacks(waitForOverlayFrame);
            view.removeCallbacks(finishOverlayRemoval);
        }
        ObjectAnimator animation = visibilityAnimation;
        visibilityAnimation = null;
        if (animation != null) animation.cancel();
    }

    private void startForegroundNotification() {
        Context localized = AppLanguage.localized(this);
        notificationLocales = AppLanguage.locales(this);
        NotificationManager manager = getSystemService(NotificationManager.class);
        manager.createNotificationChannel(new NotificationChannel(CHANNEL, localized.getString(R.string.dashboard), NotificationManager.IMPORTANCE_LOW));
        PendingIntent open = PendingIntent.getActivity(this, 0, new Intent(this, MainActivity.class), PendingIntent.FLAG_IMMUTABLE);
        Notification notification = new Notification.Builder(this, CHANNEL)
            .setContentTitle(localized.getString(R.string.app_name))
            .setContentText(localized.getString(R.string.notification_monitoring))
            .setSmallIcon(android.R.drawable.ic_menu_info_details)
            .setContentIntent(open)
            .setOngoing(true)
            .build();
        startForeground(1, notification);
    }

    private synchronized Process startLogcat(String... options) throws IOException {
        if (!running) return null;
        List<String> command = new ArrayList<>(Arrays.asList("/system/bin/logcat", "-b", "main", "-b", "events",
            "-v", "threadtime", "-v", "epoch", "-v", "uid"));
        command.addAll(Arrays.asList(options));
        command.addAll(Arrays.asList("Luna:I", "MediaCodec:I", "wm_set_resumed_activity:I", "wm_resume_activity:I",
            "wm_pause_activity:I", "wm_stop_activity:I", "wm_finish_activity:I", "am_proc_died:I", "am_kill:I", "*:S"));
        process = new ProcessBuilder(command).redirectErrorStream(true).start();
        return process;
    }

    private void recoverPlaybackHistory(int uid, Map<String, String> decoderTypes) {
        // A service started during playback can miss the one-time decoder binding.
        // Replay the finite logcat buffers privately and publish only a surviving play context.
        CropState history = new CropState(uid, 0, decoderTypes);
        Process dump = null;
        try {
            dump = startLogcat("-d");
            if (dump == null) return;
            try (BufferedReader reader = new BufferedReader(new InputStreamReader(dump.getInputStream(), StandardCharsets.UTF_8))) {
                String line;
                while (running && (line = reader.readLine()) != null) history.acceptHistory(line, startTime);
            }
            if (running && dump.waitFor() == 0 && history.resumeHistoryAt(startTime)) {
                CropState.Snapshot snapshot = history.snapshot(startTime);
                synchronized (collectionLock) {
                    if (!running) return;
                    state = history;
                    cdn.context(snapshot.session, state.playbackPid(), "play_start_observed".equals(snapshot.playback), startTime);
                    sessions(this).diagnostic("history_snapshot", snapshot);
                }
                Log.i(TAG, "Recovered playback context crop=" + snapshot.dimensions + " range=" + snapshot.dynamicRange
                    + " decoder=" + snapshot.decoderType);
                handler.post(this::render);
            }
        } catch (IOException | RuntimeException e) {
            Log.w(TAG, "Playback history unavailable: " + e.getClass().getSimpleName());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } finally {
            if (dump != null) dump.destroy();
        }
    }

    private void readLogcat(int uid, Map<String, String> decoderTypes) {
        // The live reader resumes from the original service start to cover events that
        // arrived during the history dump. Historical records at that boundary are excluded.
        recoverPlaybackHistory(uid, decoderTypes);
        try {
            String since = String.format(Locale.US, "%d.%03d", startTime / 1000, startTime % 1000);
            Process live = startLogcat("-T", since);
            if (live == null) return;
            Log.i(TAG, "Local logcat started under uid=" + android.os.Process.myUid());
            try (BufferedReader reader = new BufferedReader(new InputStreamReader(live.getInputStream(), StandardCharsets.UTF_8))) {
                String line;
                while (running && (line = reader.readLine()) != null) {
                    CropState.Snapshot snapshot;
                    synchronized (collectionLock) {
                        if (!running) continue;
                        long now = System.currentTimeMillis();
                        boolean changed = state.accept(line, now);
                        snapshot = changed ? state.snapshot(now) : null;
                        if (changed) cdn.context(snapshot.session, state.playbackPid(),
                            "play_start_observed".equals(snapshot.playback), snapshot.eventTime, snapshot.eventKind);
                        long before = cdn.revision();
                        cdn.accept(line, now);
                        if (changed || before != cdn.revision() || cdnRevision != cdn.revision()) updateCdn(now);
                        if (!changed) continue;
                        sessions(this).diagnostic("state_event", snapshot);
                    }
                    Log.i(TAG, "event crop=" + snapshot.dimensions + " range=" + snapshot.dynamicRange
                        + " transferCode=" + snapshot.transferCode + " transfer=" + snapshot.transfer
                        + " decoder=" + snapshot.decoderType + " fps=" + snapshot.frameRate
                        + " audio=" + snapshot.audioOutput + " status=" + snapshot.status + " time=" + snapshot.observed);
                    handler.post(this::render);
                }
            }
        } catch (IOException | RuntimeException e) {
            Log.w(TAG, "Local logcat failed: " + e.getClass().getSimpleName());
        } finally {
            synchronized (this) {
                if (process != null) process.destroy();
            }
            if (running) {
                synchronized (collectionLock) {
                    if (running) {
                        state.disconnected(System.currentTimeMillis());
                        cdn.clear(System.currentTimeMillis(), "collector_disconnected");
                        geoIp.invalidate();
                        updateCdn(System.currentTimeMillis());
                        sessions(this).diagnostic("state_event", state.snapshot(System.currentTimeMillis()));
                    }
                }
                handler.post(() -> {
                    if (running) {
                        stopCollection(false, "logcat_ended");
                        stopSelf();
                    }
                });
                Log.w(TAG, "Local logcat ended");
            }
        }
    }

    private void render() {
        if (!running || view == null || state == null) return;
        CropState.Snapshot snapshot = state.snapshot(System.currentTimeMillis());
        String rate = receiveRate.value(snapshot);
        CdnConnectionState.Observation observation;
        CdnEvidence.Location location;
        synchronized (collectionLock) {
            observation = cdnObservation;
            location = cdnLocation;
        }
        boolean available = view.update(snapshot, receiveRate, connection, observation, location);
        try {
            updateOverlayVisibility(DashboardState.overlayVisible(running, hudVisible, available, Settings.canDrawOverlays(this)));
        } catch (RuntimeException e) {
            overlayTargetVisible = false;
            Log.w(TAG, "HUD unavailable: " + e.getClass().getSimpleName());
        }
        String text = "overlay crop=" + snapshot.dimensions + " range=" + snapshot.dynamicRange
                + " transferCode=" + snapshot.transferCode + " transfer=" + snapshot.transfer
                + " decoder=" + snapshot.decoderType + " fps=" + snapshot.frameRate
                + " audio=" + snapshot.audioOutput + " rx=" + rate
                + " status=" + snapshot.status + " time=" + snapshot.observed;
        if (!text.equals(lastRendered)) {
            lastRendered = text;
            Log.i(TAG, text);
        }
    }

    static boolean hudPreference(Context context) {
        return HudPreference.read(context.getSharedPreferences("hud", MODE_PRIVATE));
    }

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        String action = intent == null ? null : intent.getAction();
        if (ACTION_SERVICE_STOP.equals(action)) {
            setBackgroundStart(false);
            stopCollection(true, "diagnostics_stopped");
            stopSelf();
            return START_NOT_STICKY;
        }
        if (ACTION_SERVICE_START.equals(action)) {
            if (!startCollection()) return START_NOT_STICKY;
            setBackgroundStart(true);
            render();
            return START_STICKY;
        }
        if (!allowsBackgroundStart(this)) {
            if (!running) stopSelf();
            return START_NOT_STICKY;
        }
        SharedPreferences preferences = getSharedPreferences("hud", MODE_PRIVATE);
        // HUD/recording controls in the activity are available only while the
        // collector is active. Prior shortcut actions may still prepare it.
        if (ACTION_RECORD_START.equals(action) || ACTION_RECORD_STOP.equals(action)) {
            if (!running) {
                stopSelf();
                return START_NOT_STICKY;
            }
            synchronized (collectionLock) {
                if (ACTION_RECORD_START.equals(action)) startRecording();
                else finishRecording(true, "user_stop");
            }
            return START_STICKY;
        }
        // While the built-in accessibility service is enabled, only its internal
        // action may toggle the HUD. Legacy remapper broadcasts cannot double-toggle.
        if ((ACTION_TOGGLE.equals(action) || ACTION_PREPARE.equals(action))
                && DisplayKeyService.isEnabled(this)) {
            Log.i(TAG, "Legacy Display key action ignored while integrated service is enabled");
            if (!running) stopSelf();
            return running ? START_STICKY : START_NOT_STICKY;
        }
        if (!running && (ACTION_SHOW.equals(action) || ACTION_HIDE.equals(action))) {
            stopSelf();
            return START_NOT_STICKY;
        }
        if (!startCollection()) return START_NOT_STICKY;
        if (intent == null) hudVisible = hudPreference(this);
        else if (ACTION_TOGGLE.equals(action) || ACTION_KEY_TOGGLE.equals(action)) hudVisible = !hudVisible;
        else if (ACTION_SHOW.equals(action)) hudVisible = true;
        else if (ACTION_HIDE.equals(action)) hudVisible = false;
        else if (ACTION_PREPARE.equals(action) || ACTION_KEY_PREPARE.equals(action)) {
            Log.i(TAG, "HUD collection ready, visible=" + hudVisible);
            return START_STICKY;
        }
        else return START_STICKY;
        HudPreference.write(preferences, hudVisible);
        render();
        Log.i(TAG, "HUD visible=" + hudVisible + " attached=" + attached
            + " crop=" + state.snapshot(System.currentTimeMillis()).dimensions);
        return START_STICKY;
    }

    private void stopCollection(boolean normal, String reason) {
        if (shuttingDown) return;
        shuttingDown = true;
        synchronized (collectionLock) {
            try {
                if (cdn != null && geoIp != null) {
                    cdn.clear(System.currentTimeMillis(), reason);
                    geoIp.invalidate();
                    updateCdn(System.currentTimeMillis());
                }
            } catch (RuntimeException e) {
                Log.w(TAG, "Final CDN observation unavailable", e);
            } finally {
                running = false;
                finishRecording(normal, reason);
                if (geoIp != null) geoIp.close();
                if (geoIpClient != null) geoIpClient.close();
            }
        }
        if (cdnSettings != null) cdnSettings.preferences().unregisterOnSharedPreferenceChangeListener(cdnConsent);
        if (cdnCallbackRegistered) {
            connectivity.unregisterNetworkCallback(cdnNetworkCallback);
            cdnCallbackRegistered = false;
        }
        handler.removeCallbacksAndMessages(null);
        synchronized (this) {
            if (process != null) process.destroy();
        }
        cancelVisibilityAnimation();
        try { removeOverlay(); }
        catch (RuntimeException e) { Log.w(TAG, "HUD removal failed", e); }
        hudVisible = false;
        serviceRunning = false;
        view = null;
        stopForeground(STOP_FOREGROUND_REMOVE);
        Log.i(TAG, "Overlay stopped");
    }

    // Called while holding collectionLock, so a logcat event cannot appear after
    // the final sample and footer. A failed final sample retains the partial log.
    private void finishRecording(boolean normal, String reason) {
        sessions(this).finish(normal, reason, () -> {
            if (physicalNetwork != null && state != null) recordSample("end");
        });
    }

    @Override public void onDestroy() {
        stopCollection(false, "service_destroyed");
        super.onDestroy();
    }

    @Override public IBinder onBind(Intent intent) { return null; }
}
