package com.atvdiagnostics;

import org.json.JSONArray;
import org.json.JSONObject;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

/** Adapted from Presto's PopMappings and NativePopResolver (Apache-2.0). */
final class CdnPopMappings {
    interface Assets { String read(String path) throws Exception; }
    private final Map<CdnEvidence.Provider, Map<String, CdnEvidence.Location>> datasets = new HashMap<>();
    CdnPopMappings(Assets assets) {
        load(assets, CdnEvidence.Provider.FASTLY, "fastly-pops", "fastly_pop", "[A-Z]{3}");
        load(assets, CdnEvidence.Provider.APPLE, "apple-locations", "apple_location", "[a-z]{5}");
    }
    private void load(Assets assets, CdnEvidence.Provider provider, String file, String namespace, String pattern) {
        try {
            JSONObject root = new JSONObject(assets.read("cdn/" + file + ".json"));
            int revision = root.getInt("data_revision");
            if (root.getInt("schema_version") != 1 || revision < 1 || !namespace.equals(root.getString("code_namespace"))
                    || !provider.name().toLowerCase(Locale.ROOT).equals(root.getString("provider"))) return;
            JSONArray entries = root.getJSONArray("entries");
            JSONObject sources = root.getJSONObject("sources");
            JSONArray bases = root.getJSONArray("evidence_bases");
            Map<String, CdnEvidence.Location> mapped = new HashMap<>();
            for (int i = 0; i < entries.length(); i++) {
                JSONObject row = entries.getJSONObject(i);
                String code = row.getString("code");
                if (!code.matches(pattern) || mapped.containsKey(code)) return;
                JSONArray refs = row.getJSONArray("source_refs");
                if (refs.length() == 0 || bases.getString(row.getInt("evidence_basis")).trim().isEmpty()) return;
                for (int j = 0; j < refs.length(); j++) if (!sources.has(refs.getString(j))) return;
                JSONObject city = row.optJSONObject("city"), region = row.optJSONObject("region"), country = row.getJSONObject("country");
                String countryCode = row.getString("country_code");
                String granularity = row.getString("granularity");
                if (!countryCode.matches("[A-Z]{2}") || !("city".equals(granularity) && city != null
                        || "region".equals(granularity) && city == null && region != null)) return;
                JSONObject place = city != null ? city : region;
                JSONArray qualifiers = row.optJSONArray("qualifications");
                boolean unverified = false;
                if (qualifiers != null) for (int j = 0; j < qualifiers.length(); j++) {
                    String qualifier = qualifiers.getString(j);
                    if ("media_namespace_unverified".equals(qualifier)) unverified = true;
                    else if (!"source_qualified".equals(qualifier)) return;
                }
                mapped.put(code, unverified ? null : new CdnEvidence.Location(city == null ? null : city.getString("en"),
                    region == null ? null : region.getString("en"), countryCode, country.getString("en"), place.getString("zh_cn"),
                    "presto_" + namespace + "_r" + revision, provider == CdnEvidence.Provider.FASTLY ? CdnEvidence.Confidence.HIGH : CdnEvidence.Confidence.MEDIUM, false));
            }
            datasets.put(provider, mapped);
        } catch (Exception ignored) { /* Invalid snapshot affects only its namespace. */ }
    }
    CdnEvidence.Location resolve(CdnEvidence.Provider provider, String code, boolean verifiedDeliveryRole) {
        if (!verifiedDeliveryRole || code == null) return null;
        Map<String, CdnEvidence.Location> map = datasets.get(provider);
        if (map == null) return null;
        return map.get(provider == CdnEvidence.Provider.FASTLY ? code.toUpperCase(Locale.ROOT) : code.toLowerCase(Locale.ROOT));
    }

    // Matching bilingual place names are translations only. GeoIP retains its
    // own source and confidence and never inherits a POP code.
    CdnEvidence.Location localize(CdnEvidence.Location location) {
        if (location == null || !location.estimated || location.city == null) return location;
        for (Map<String, CdnEvidence.Location> map : datasets.values()) {
            for (CdnEvidence.Location entry : map.values()) {
                if (entry != null && location.countryCode.equals(entry.countryCode) && location.city.equalsIgnoreCase(entry.city))
                    return new CdnEvidence.Location(location.city, location.region, location.countryCode, location.country,
                        entry.localPlace, location.source, location.confidence, true);
            }
        }
        return location;
    }
}
