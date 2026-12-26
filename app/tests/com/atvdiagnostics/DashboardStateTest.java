package com.atvdiagnostics;

import android.content.SharedPreferences;
import java.lang.reflect.Proxy;
import java.util.HashMap;
import java.util.Map;

public final class DashboardStateTest {
    private static void check(boolean condition) { if (!condition) throw new AssertionError("Dashboard state mismatch"); }

    private static SharedPreferences preferences(Map<String, Boolean> disk) {
        return (SharedPreferences) Proxy.newProxyInstance(SharedPreferences.class.getClassLoader(),
            new Class[]{SharedPreferences.class}, (proxy, method, args) -> {
                if (method.getName().equals("getBoolean")) return disk.getOrDefault((String) args[0], (Boolean) args[1]);
                if (method.getName().equals("edit")) return Proxy.newProxyInstance(SharedPreferences.Editor.class.getClassLoader(),
                    new Class[]{SharedPreferences.Editor.class}, (editor, edit, values) -> {
                        if (edit.getName().equals("putBoolean")) {
                            disk.put((String) values[0], (Boolean) values[1]);
                            return editor;
                        }
                        if (edit.getName().equals("apply")) return null;
                        throw new AssertionError(edit.getName());
                    });
                throw new AssertionError(method.getName());
            });
    }
    public static void main(String[] args) {
        Map<String, Boolean> disk = new HashMap<>();
        check(!HudPreference.read(preferences(disk)));
        for (boolean wanted : new boolean[]{true, false}) {
            HudPreference.write(preferences(disk), wanted);
            DashboardState off = new DashboardState(true, true, false, HudPreference.read(preferences(disk)), false);
            check(off.serviceControl && !off.hudControl && !off.recordControl && off.hudPreference == wanted);
            check(!DashboardState.overlayVisible(false, wanted, true, true));
            DashboardState afterRestart = new DashboardState(true, true, true, HudPreference.read(preferences(disk)), false);
            check(afterRestart.hudControl && afterRestart.recordControl && afterRestart.hudPreference == wanted);
            check(DashboardState.overlayVisible(true, wanted, true, true) == wanted);
        }
        DashboardState hiddenRecording = new DashboardState(true, true, true, false, true);
        check(hiddenRecording.recordControl && hiddenRecording.recording);
        check(!DashboardState.overlayVisible(true, false, true, true));
        DashboardState noOverlay = new DashboardState(true, false, true, true, false);
        check(!noOverlay.hudControl && noOverlay.hudPreference && noOverlay.recordControl);
        check(!DashboardState.overlayVisible(true, true, true, false));
        check(!DashboardState.overlayVisible(true, true, false, true));
        DashboardState noLogs = new DashboardState(false, true, false, true, false);
        check(!noLogs.serviceControl && !noLogs.hudControl && !noLogs.recordControl);
        check(disk.containsKey("visible"));
        System.out.println("DashboardStateTest passed: persisted HUD preference, permissions, service lifecycle, HUD visibility and recording independence");
    }
}
