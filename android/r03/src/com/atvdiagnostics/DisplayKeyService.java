package com.atvdiagnostics;

import android.Manifest;
import android.accessibilityservice.AccessibilityService;
import android.accessibilityservice.AccessibilityServiceInfo;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.provider.Settings;
import android.util.Log;
import android.util.SparseIntArray;
import android.view.InputDevice;
import android.view.KeyEvent;
import android.view.ViewConfiguration;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityManager;

// Display-key filtering and full-screen/Activity detection adapted from
// BRAVIA Key Remap (Copyright 2026 Aud-Sin, MIT); see assets/licenses.
public final class DisplayKeyService extends AccessibilityService {
    private static final int DISPLAY_KEY_CODE = 165;
    private static final int DISPLAY_SCAN_CODE = 358;
    private final SparseIntArray held = new SparseIntArray();
    private String activePackage;

    static boolean isEnabled(Context context) {
        AccessibilityManager manager = context.getSystemService(AccessibilityManager.class);
        ComponentName ownService = new ComponentName(context, DisplayKeyService.class);
        for (AccessibilityServiceInfo info : manager.getEnabledAccessibilityServiceList(
                AccessibilityServiceInfo.FEEDBACK_ALL_MASK)) {
            if (ownService.equals(ComponentName.unflattenFromString(info.getId()))) return true;
        }
        return false;
    }

    @Override protected void onServiceConnected() {
        held.clear();
        activePackage = null;
    }

    private boolean inAppleTv() { return CropState.PACKAGE.equals(activePackage); }

    private boolean available() {
        return OverlayService.allowsBackgroundStart(this) && Settings.canDrawOverlays(this)
            && checkSelfPermission(Manifest.permission.READ_LOGS) == PackageManager.PERMISSION_GRANTED;
    }

    @Override protected boolean onKeyEvent(KeyEvent event) {
        if (event.getKeyCode() != DISPLAY_KEY_CODE || event.getScanCode() != DISPLAY_SCAN_CODE
                || event.isFromSource(InputDevice.SOURCE_GAMEPAD)
                || event.isFromSource(InputDevice.SOURCE_JOYSTICK)) return false;
        int device = event.getDeviceId();
        int decision = held.get(device);
        if (event.getAction() == KeyEvent.ACTION_DOWN) {
            if (event.getRepeatCount() == 0 && held.indexOfKey(device) < 0) {
                decision = available() && inAppleTv() ? 1 : 0;
                held.put(device, decision);
            } else if (event.getRepeatCount() > 0 && decision == 1) {
                decision = 2;
                held.put(device, decision);
            }
        } else if (event.getAction() == KeyEvent.ACTION_UP) {
            held.delete(device);
            if (decision == 1 && !event.isCanceled()
                    && event.getEventTime() - event.getDownTime() < ViewConfiguration.getLongPressTimeout()
                    && inAppleTv() && available()) {
                dispatch(OverlayService.ACTION_KEY_TOGGLE);
            }
        }
        return decision != 0;
    }

    @Override public void onAccessibilityEvent(AccessibilityEvent event) {
        if (event.getEventType() != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED
            || event.getPackageName() == null || event.getClassName() == null) return;
        String next = event.getPackageName().toString();
        if (next.equals(activePackage)) return;
        if (!event.isFullScreen()) {
            try {
                getPackageManager().getActivityInfo(new ComponentName(next, event.getClassName().toString()), 0);
            } catch (PackageManager.NameNotFoundException e) {
                return;
            }
        }
        activePackage = next;
        if (inAppleTv() && available()) dispatch(OverlayService.ACTION_KEY_PREPARE);
    }

    private void dispatch(String action) {
        try {
            startForegroundService(new Intent(this, OverlayService.class).setAction(action));
            if (OverlayService.ACTION_KEY_TOGGLE.equals(action))
                Log.i("ATVDiagnostics", "Integrated Display key short press accepted");
        } catch (IllegalStateException | SecurityException e) {
            Log.w("ATVDiagnostics", "Display key service dispatch failed", e);
        }
    }

    @Override public void onInterrupt() { }
}
