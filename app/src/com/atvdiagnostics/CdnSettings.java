package com.atvdiagnostics;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.SystemClock;
import org.json.JSONObject;
import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;

/** Versioned consent and private cache; consent withdrawal removes cached geography. */
final class CdnSettings implements GeoIpResolver.Store {
    static final String KEY = "freeipapi_consent_v1";
    private final SharedPreferences preferences;
    CdnSettings(Context context) { preferences = context.getSharedPreferences("cdn_geoip", Context.MODE_PRIVATE); }
    SharedPreferences preferences() { return preferences; }
    boolean enabled() { return preferences.getBoolean(KEY, false); }
    void setEnabled(boolean enabled) {
        SharedPreferences.Editor editor = preferences.edit().putBoolean(KEY, enabled)
            .putLong("decision_utc", System.currentTimeMillis());
        if (!enabled) editor.remove("cache");
        editor.apply();
    }
    @Override public Map<String, GeoIpResolver.Entry> load() {
        Map<String, GeoIpResolver.Entry> entries = new HashMap<>();
        if (!enabled()) return entries;
        try {
            JSONObject root = GeoIpJson.parse(preferences.getString("cache", "{}"));
            if (root == null) return entries;
            Iterator<String> keys = root.keys();
            long now = System.currentTimeMillis(), elapsed = SystemClock.elapsedRealtime();
            while (keys.hasNext() && entries.size() < GeoIpResolver.CAPACITY) {
                String key = keys.next();
                JSONObject row = root.optJSONObject(key);
                if (!key.matches("[0-9a-f]{64}") || row == null) continue;
                long acquired = row.optLong("acquired", 0);
                if (acquired <= 0 || acquired > now || now - acquired >= GeoIpResolver.POSITIVE_TTL) continue;
                CdnEvidence.Location location = null;
                if (!row.optBoolean("proxy")) {
                    String code = FreeIpApiClient.countryCode(row.opt("country_code"));
                    if (code == null) continue;
                    location = new CdnEvidence.Location(FreeIpApiClient.place(row.opt("city")),
                        FreeIpApiClient.place(row.opt("region")), code, FreeIpApiClient.place(row.opt("country")),
                        null, "freeipapi", CdnEvidence.Confidence.LOW, true);
                }
                entries.put(key, new GeoIpResolver.Entry(location, acquired,
                    GeoIpResolver.deadline(elapsed, GeoIpResolver.POSITIVE_TTL - (now - acquired))));
            }
        } catch (Exception ignored) { entries.clear(); }
        return entries;
    }
    @Override public void save(Map<String, GeoIpResolver.Entry> entries) {
        if (!enabled()) return;
        JSONObject root = new JSONObject();
        try {
            for (Map.Entry<String, GeoIpResolver.Entry> item : entries.entrySet()) {
                GeoIpResolver.Entry entry = item.getValue();
                CdnEvidence.Location l = entry.location;
                JSONObject row = SessionLog.json("acquired", entry.acquired, "proxy", l == null);
                if (l != null) {
                    row.put("city", l.city); row.put("region", l.region);
                    row.put("country", l.country); row.put("country_code", l.countryCode);
                }
                root.put(item.getKey(), row);
            }
            // The consent listener fences the worker, and disabled caches are never read.
            if (enabled()) preferences.edit().putString("cache", root.toString()).apply();
        } catch (Exception ignored) { }
    }
    @Override public void clear() { preferences.edit().remove("cache").apply(); }
    @Override public long cooldown() { return preferences.getLong("cooldown_utc", 0); }
    @Override public void cooldown(long utc) { preferences.edit().putLong("cooldown_utc", utc).apply(); }
}
