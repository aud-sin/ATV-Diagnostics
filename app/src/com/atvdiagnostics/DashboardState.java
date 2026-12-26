package com.atvdiagnostics;

/** Dashboard controls derived from permissions, service state and the persisted user choice. */
final class DashboardState {
    final boolean serviceControl, hudControl, hudPreference, recordControl, recording;

    DashboardState(boolean logPermission, boolean overlayPermission, boolean running,
                   boolean hudPreference, boolean recording) {
        serviceControl = running || logPermission;
        hudControl = running && overlayPermission;
        this.hudPreference = hudPreference;
        this.recording = recording;
        recordControl = running || recording;
    }

    static boolean overlayVisible(boolean running, boolean preference, boolean available, boolean permission) {
        return running && preference && available && permission;
    }
}
