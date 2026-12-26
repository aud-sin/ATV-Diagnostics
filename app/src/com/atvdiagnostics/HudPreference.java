package com.atvdiagnostics;

import android.content.SharedPreferences;

/** Existing preference storage shared by the activity, service and remote shortcut. */
final class HudPreference {
    static boolean read(SharedPreferences preferences) {
        return preferences.getBoolean("visible", false);
    }

    static void write(SharedPreferences preferences, boolean visible) {
        preferences.edit().putBoolean("visible", visible).apply();
    }
}
