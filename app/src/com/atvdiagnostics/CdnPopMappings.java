package com.atvdiagnostics;

import org.json.JSONArray;
import org.json.JSONObject;
import java.text.Normalizer;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

/** Adapted from Presto's PopMappings and NativePopResolver (Apache-2.0). */
final class CdnPopMappings {
    interface Assets { String read(String path) throws Exception; }
    private final Map<CdnEvidence.Provider, Map<String, CdnEvidence.Location>> datasets = new HashMap<>();
    private final Map<String, BilingualName> translations = new HashMap<>();

    private static final class BilingualName {
        final String english, chinese;
        BilingualName(JSONObject place) throws Exception {
            english = place.getString("en");
            chinese = place.getString("zh_cn");
        }
    }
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
            Map<String, BilingualName> names = new HashMap<>();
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
                // The place labels are useful independently of a code's media-delivery role.
                if (city != null) addName(names, countryCode, new BilingualName(city));
                if (region != null) addName(names, countryCode, new BilingualName(region));
            }
            datasets.put(provider, mapped);
            for (Map.Entry<String, BilingualName> name : names.entrySet())
                mergeName(translations, name.getKey(), name.getValue());
        } catch (Exception ignored) { /* Invalid snapshot affects only its namespace. */ }
    }
    CdnEvidence.Location resolve(CdnEvidence.Provider provider, String code, boolean verifiedDeliveryRole) {
        if (!verifiedDeliveryRole || code == null) return null;
        Map<String, CdnEvidence.Location> map = datasets.get(provider);
        if (map == null) return null;
        return map.get(provider == CdnEvidence.Provider.FASTLY ? code.toUpperCase(Locale.ROOT) : code.toLowerCase(Locale.ROOT));
    }

    private static String key(String countryCode, String name) {
        if (name == null) return null;
        String normalized = Normalizer.normalize(name, Normalizer.Form.NFKD)
            .replaceAll("\\p{M}+", "").trim().replaceAll("\\s+", " ").toLowerCase(Locale.ROOT);
        return normalized.isEmpty() ? null : countryCode + ":" + normalized;
    }

    private static void addName(Map<String, BilingualName> names, String countryCode, BilingualName name) {
        mergeName(names, key(countryCode, name.english), name);
        mergeName(names, key(countryCode, name.chinese), name);
    }

    private static void mergeName(Map<String, BilingualName> names, String key, BilingualName name) {
        if (key == null) return;
        if (!names.containsKey(key)) names.put(key, name);
        else {
            BilingualName previous = names.get(key);
            if (previous == null || name == null || !previous.english.equals(name.english)
                    || !previous.chinese.equals(name.chinese)) names.put(key, null);
        }
    }

    // Select a known display name without changing the source geography or its confidence.
    CdnEvidence.Location localize(CdnEvidence.Location location) {
        if (location == null || !location.estimated) return location;
        BilingualName match = translations.get(key(location.countryCode, location.city));
        if (match == null) match = translations.get(key(location.countryCode, location.region));
        // Location.place provides the localized ISO country when neither name is known.
        return match == null ? location.withDisplayPlace(null, null)
            : location.withDisplayPlace(match.english, match.chinese);
    }
}
