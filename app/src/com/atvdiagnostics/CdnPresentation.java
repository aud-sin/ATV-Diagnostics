package com.atvdiagnostics;

import java.util.Locale;

final class CdnPresentation {
    static String line(CdnConnectionState.Observation observation, CdnEvidence.Location location, Locale language) {
        if (observation == null || observation.attribution.provider == null || location == null) return null;
        String place = location.place(language);
        if (place == null || place.trim().isEmpty()) return null;
        return "CDN · " + observation.attribution.provider.label + " · " + place;
    }
}
