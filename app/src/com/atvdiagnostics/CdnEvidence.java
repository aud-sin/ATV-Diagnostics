package com.atvdiagnostics;

import java.net.InetAddress;
import java.net.UnknownHostException;
import java.util.Locale;
import java.util.Objects;

/** Adapted from Presto's CdnProviderAttribution, CdnHeaders and GeoIpEvidence (Apache-2.0). */
final class CdnEvidence {
    enum Provider {
        APPLE("Apple"), FASTLY("Fastly"), AKAMAI("Akamai");
        final String label;
        Provider(String label) { this.label = label; }
    }
    enum Confidence { UNKNOWN, LOW, MEDIUM, HIGH, CONFLICTING }
    static final class Attribution {
        final Provider provider;
        final Confidence confidence;
        final String source;
        Attribution(Provider provider, Confidence confidence, String source) {
            this.provider = provider; this.confidence = confidence; this.source = source;
        }
    }

    static String hostname(String input) {
        if (input == null) return null;
        String host = input.toLowerCase(Locale.ROOT);
        if (host.endsWith(".")) host = host.substring(0, host.length() - 1);
        if (host.length() > 253 || !host.matches("[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?(?:\\.[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?)+")) return null;
        return host;
    }

    private static boolean domain(String host, String suffix) {
        return host.equals(suffix) || host.endsWith("." + suffix);
    }

    static Provider deliveryDomain(String input) {
        String host = hostname(input);
        if (host == null) return null;
        if (domain(host, "fastly.net")) return Provider.FASTLY;
        if (domain(host, "edgesuite.net") || domain(host, "akamaiedge.net") || domain(host, "akamai.net")) return Provider.AKAMAI;
        if (host.endsWith(".ec.edge.apple")) return Provider.APPLE;
        return null;
    }

    // Independent DNS/network evidence alone is insufficient for delivery attribution.
    static Attribution identify(String finalHost, Provider associatedDelivery, Provider auxiliaryNetwork) {
        Provider host = deliveryDomain(finalHost);
        Provider candidate = host == null ? associatedDelivery : host;
        if (host != null && associatedDelivery != null && host != associatedDelivery
                || candidate != null && auxiliaryNetwork != null && candidate != auxiliaryNetwork)
            return new Attribution(null, Confidence.CONFLICTING, "conflicting_delivery_evidence");
        if (candidate == null) return new Attribution(null, Confidence.UNKNOWN, auxiliaryNetwork == null ? "none" : "peer_network_only");
        return new Attribution(candidate, Confidence.LOW, host != null ? "luna_delivery_hostname" : "associated_delivery_candidate");
    }

    /**
     * Exactly matched peers independently observed delivering Apple TV HLS in
     * Presto's verified TLS exchanges (docs/cdn-intelligence.md). This is
     * delivery-specific historical evidence, not an ASN or a pathway-name rule.
     * Even an exact match is only a low-confidence candidate today.
     */
    static Attribution identifyMediaPeer(String host, InetAddress peer) {
        Provider historical = publicAddress(peer) ? historicalMediaPeer(peer) : null;
        Attribution direct = identify(host, null, historical);
        if (direct.provider != null || direct.confidence == Confidence.CONFLICTING || historical == null || !knownMediaHost(host)) return direct;
        return new Attribution(historical, Confidence.LOW, "presto_historical_verified_hls_peer");
    }

    static boolean knownMediaHost(String host) {
        return "vod-ap-aoc.tv.apple.com".equals(host) || "vod-ap1-aoc.tv.apple.com".equals(host)
            || "vod-fa-aoc.tv.apple.com".equals(host) || "vod-ak-aoc.tv.apple.com".equals(host);
    }

    private static Provider historicalMediaPeer(InetAddress peer) {
        if (matches(peer, "146.75.115.6", "199.232.163.6")) return Provider.FASTLY;
        if (matches(peer, "104.116.243.121", "2600:140e:3:1b::b81c:7ae", "23.195.81.42")) return Provider.AKAMAI;
        if (matches(peer, "17.253.117.135", "17.253.117.136", "2403:300:a30:f000::135", "200.25.8.144", "2800:1e0:a02:180::1"))
            return Provider.APPLE;
        return null;
    }

    private static boolean matches(InetAddress peer, String... candidates) {
        for (String candidate : candidates) if (peer.equals(address(candidate))) return true;
        return false;
    }

    /** Numeric literals only, including mapped IPv4. No hostname resolution. */
    static InetAddress address(String literal) {
        if (literal == null || literal.length() > 45 || !literal.matches("[0-9a-fA-F:.]+")) return null;
        if (literal.contains(".")) {
            String[] parts = literal.substring(literal.lastIndexOf(':') + 1).split("\\.", -1);
            if (parts.length != 4) return null;
            for (String part : parts)
                if (!part.matches("0|[1-9][0-9]{0,2}") || Integer.parseInt(part) > 255) return null;
        } else if (!literal.contains(":")) return null;
        try { return InetAddress.getByAddress(InetAddress.getByName(literal).getAddress()); }
        catch (UnknownHostException e) { return null; }
    }

    static InetAddress socketAddress(String endpoint) {
        if (endpoint == null) return null;
        int colon = endpoint.lastIndexOf(':');
        if (colon < 0 || !endpoint.substring(colon + 1).matches("[0-9]{1,5}")) return null;
        int port = Integer.parseInt(endpoint.substring(colon + 1));
        if (port < 1 || port > 65535) return null;
        String host = endpoint.substring(0, colon);
        if (host.startsWith("[") && host.endsWith("]")) host = host.substring(1, host.length() - 1);
        return address(host);
    }

    static boolean publicAddress(InetAddress address) {
        if (address == null || address.isAnyLocalAddress() || address.isLoopbackAddress() ||
                address.isSiteLocalAddress() || address.isLinkLocalAddress() || address.isMulticastAddress()) return false;
        byte[] bytes = address.getAddress();
        int a = bytes[0] & 255, b = bytes[1] & 255, c = bytes[2] & 255;
        if (bytes.length == 4) {
            return a >= 1 && a <= 223 && !(a == 100 && b >= 64 && b <= 127)
                && !(a == 192 && ((b == 0 && (c == 0 || c == 2)) || (b == 88 && c == 99)
                    || (b == 31 && c == 196) || (b == 52 && c == 193) || (b == 175 && c == 48)))
                && !(a == 198 && (b == 18 || b == 19 || (b == 51 && c == 100)))
                && !(a == 203 && b == 0 && c == 113);
        }
        int first = a * 256 + b, second = c * 256 + (bytes[3] & 255), third = (bytes[4] & 255) * 256 + (bytes[5] & 255);
        return first >= 0x2000 && first <= 0x3fff && first != 0x2002
            && !(first == 0x3fff && second < 0x1000)
            && !(first == 0x2001 && (second < 0x200 || second == 0xdb8))
            && !(first == 0x2620 && second == 0x4f && third == 0x8000);
    }

    static boolean geoIpEligible(CdnConnectionState.Observation observation, boolean directRoute,
            java.util.Set<InetAddress> localAddresses) {
        return observation != null && directRoute && observation.directCandidate
            && publicAddress(observation.remote) && localAddresses.contains(observation.local)
            && !localAddresses.contains(observation.remote);
    }

    static final class Location {
        final String city, region, countryCode, country, displayPlace, localPlace, source;
        final Confidence confidence;
        final boolean estimated;
        Location(String city, String region, String countryCode, String country, String localPlace,
                String source, Confidence confidence, boolean estimated) {
            this(city, region, countryCode, country, null, localPlace, source, confidence, estimated);
        }
        private Location(String city, String region, String countryCode, String country, String displayPlace,
                         String localPlace, String source, Confidence confidence, boolean estimated) {
            this.city = city; this.region = region; this.countryCode = countryCode; this.country = country;
            this.displayPlace = displayPlace;
            this.localPlace = localPlace; this.source = source; this.confidence = confidence; this.estimated = estimated;
        }
        Location withDisplayPlace(String english, String chinese) {
            return new Location(city, region, countryCode, country, english, chinese, source, confidence, estimated);
        }
        String place(Locale locale) {
            if ("zh".equals(locale.getLanguage()) && localPlace != null) return localPlace;
            if (displayPlace != null) return displayPlace;
            if (!estimated) {
                if (city != null) return city;
                if (region != null) return region;
            }
            String localizedCountry = new Locale("", countryCode).getDisplayCountry(locale);
            return localizedCountry.isEmpty() ? country : localizedCountry;
        }
        @Override public boolean equals(Object other) {
            if (!(other instanceof Location)) return false;
            Location x = (Location) other;
            return Objects.equals(city, x.city) && Objects.equals(region, x.region) && Objects.equals(countryCode, x.countryCode)
                && Objects.equals(country, x.country) && Objects.equals(displayPlace, x.displayPlace)
                && Objects.equals(localPlace, x.localPlace)
                && Objects.equals(source, x.source) && confidence == x.confidence && estimated == x.estimated;
        }
        @Override public int hashCode() { return Objects.hash(city, region, countryCode, country, displayPlace, localPlace, source, confidence, estimated); }
    }
}
