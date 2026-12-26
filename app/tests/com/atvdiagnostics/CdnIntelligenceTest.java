package com.atvdiagnostics;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.net.InetAddress;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.security.cert.Certificate;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.BooleanSupplier;
import javax.net.ssl.HttpsURLConnection;
import org.json.JSONObject;

/** Host-side fixtures derived from Presto's attribution, POP, HTTP, cache and lifecycle tests. */
public final class CdnIntelligenceTest {
    private static final long START = 1798120000000L;
    private static final int UID = 10042, PID = 1664;
    private static final String FASTLY = "vod-fa-aoc.tv.apple.com", APPLE = "vod-ap-aoc.tv.apple.com", AKAMAI = "vod-ak-aoc.tv.apple.com";
    private static final InetAddress PEER = CdnEvidence.address("146.75.115.6");

    private static void eq(Object expected, Object actual) {
        if (!Objects.equals(expected, actual)) throw new AssertionError(expected + " != " + actual);
    }
    private static void check(boolean value) { eq(true, value); }
    private static void await(BooleanSupplier condition) throws Exception {
        long until = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
        while (!condition.getAsBoolean() && System.nanoTime() < until) Thread.sleep(5);
        check(condition.getAsBoolean());
    }
    private static String line(long time, int uid, int pid, String detail) {
        return String.format(Locale.US, "%d.%03d %d %d 2096 I Luna: %s", time / 1000, time % 1000, uid, pid, detail);
    }
    private static void accept(CdnConnectionState state, long time, String detail) {
        state.accept(line(time, UID, PID, detail), time);
    }
    private static void close(CdnConnectionState state, long time, String id, String host, String peer, int proxy, boolean connected) {
        String status = connected ? "STATE_CONNECTED" : "STATE_CONNECTING";
        String socket = connected ? "CONNECTED" : "NOT_CONNECTED";
        String tls = connected ? "SSL negotiation finished successfully" : "before SSL initialization";
        accept(state, time, "ConnectionRequest.cpp:2131 <W> [" + id + "] Close connection to " + host + ". State: " + status +
            ", proxyState: " + proxy + ", httpType: 1, reason: " + (connected ? "REQUEST_CANCELLED" : "HTTP_CONNECTION_TIMEOUT") +
            " sockStatus: 0, Socket: " + socket + ", sslState: " + tls + ", sendQ: 0, recvQ: 1, canSend: 1, canRecv: 0, activity 56 ms ago");
        accept(state, time, "ConnectionRequest.cpp:2140 <W> [" + id + "] host: '" + host + "' connection state: " + status
            + ", Socket state: " + socket + ", Proxy state: " + proxy + ", SSL state: " + tls);
        accept(state, time, "ConnectionRequest.cpp:2141 <W> [" + id + "] remote address: " + peer + " | local address: 192.168.1.2:50500");
    }
    private static void attributionAndAddresses() {
        eq(CdnEvidence.Provider.FASTLY, CdnEvidence.identify("foo.fastly.net", null, null).provider);
        eq(CdnEvidence.Provider.AKAMAI, CdnEvidence.identify("edge.akamaiedge.net", null, null).provider);
        eq(CdnEvidence.Provider.APPLE, CdnEvidence.identify("edge.ec.edge.apple", null, null).provider);
        eq(null, CdnEvidence.identify("vod-ap-aoc.tv.apple.com", null, CdnEvidence.Provider.FASTLY).provider);
        eq(null, CdnEvidence.identify("foo.aaplimg.com", null, null).provider);
        eq(null, CdnEvidence.identify("foo.akadns.net", null, null).provider);
        eq(null, CdnEvidence.identify("fastly.net.example.com", null, null).provider);
        eq(CdnEvidence.Confidence.CONFLICTING, CdnEvidence.identify("foo.fastly.net", CdnEvidence.Provider.AKAMAI, null).confidence);
        eq(CdnEvidence.Confidence.CONFLICTING, CdnEvidence.identify("foo.fastly.net", null, CdnEvidence.Provider.APPLE).confidence);
        eq(CdnEvidence.Provider.FASTLY, CdnEvidence.identifyMediaPeer(FASTLY, PEER).provider);
        eq(CdnEvidence.Confidence.LOW, CdnEvidence.identifyMediaPeer(FASTLY, PEER).confidence);
        eq(CdnEvidence.Provider.APPLE, CdnEvidence.identifyMediaPeer(APPLE, CdnEvidence.address("17.253.117.136")).provider);
        eq(CdnEvidence.Provider.AKAMAI, CdnEvidence.identifyMediaPeer(APPLE, CdnEvidence.address("2600:140e:3:1b::b81c:7ae")).provider);
        eq(CdnEvidence.Provider.FASTLY, CdnEvidence.identifyMediaPeer("vod-ap1-aoc.tv.apple.com", PEER).provider);
        eq(null, CdnEvidence.identifyMediaPeer("uts-api.itunes.apple.com", PEER).provider);
        eq(null, CdnEvidence.identifyMediaPeer(FASTLY, CdnEvidence.address("8.8.8.8")).provider);
        eq(CdnEvidence.Confidence.CONFLICTING, CdnEvidence.identifyMediaPeer("edge.akamai.net", PEER).confidence);
        for (String s : new String[]{"198.18.0.1", "198.19.255.255", "192.168.0.1", "10.0.0.1", "172.16.0.1", "127.0.0.1",
                "169.254.1.2", "100.64.0.1", "0.0.0.0", "192.0.2.1", "192.88.99.1", "198.51.100.2", "203.0.113.2", "224.0.0.1",
                "2001:2::1", "2001:db8::1", "fc00::1", "fe80::1", "::1", "::ffff:198.18.1.1", "3fff::1", "2620:4f:8000::1",
                "example.com", "012.1.1.1", "127.1", "1.2.3.256", "2001:4860::1%wlan0"}) {
            if (CdnEvidence.publicAddress(CdnEvidence.address(s))) throw new AssertionError("Ineligible address accepted: " + s);
        }
        check(CdnEvidence.publicAddress(PEER));
        check(CdnEvidence.publicAddress(CdnEvidence.address("2600:140e:3:1b::b81c:7ae")));
        eq(PEER, CdnEvidence.address("::ffff:146.75.115.6"));
        eq(CdnEvidence.address("2600:140e:3:1b::b81c:7ae"), CdnEvidence.socketAddress("[2600:140e:3:1b::b81c:7ae]:443"));
    }
    private static CdnConnectionState.Observation connectionLifecycle() {
        CdnConnectionState state = new CdnConnectionState(UID, START);
        close(state, START + 100, "0x1", FASTLY, "146.75.115.6:443", 0, true);
        eq(null, state.observation(START + 100));
        state.context(1, PID, true, START + 200);
        close(state, START + 300, "0x1", "s.mzstatic.com", "146.75.115.6:443", 0, true);
        eq(null, state.observation(START + 300));
        close(state, START + 400, "0x2", FASTLY, "198.18.0.19:443", 0, false);
        eq(null, state.observation(START + 400));
        close(state, START + 500, "0x3", FASTLY, "198.18.0.19:443", 0, true);
        eq(null, state.observation(START + 500).attribution.provider);
        eq(false, state.observation(START + 500).directCandidate);
        close(state, START + 600, "0x3", FASTLY, "146.75.115.6:443", 0, true);
        CdnConnectionState.Observation fastly = state.observation(START + 600);
        eq("recent_closed", fastly.connectionState);
        eq(CdnEvidence.Provider.FASTLY, fastly.attribution.provider);
        check(fastly.directCandidate);
        check(CdnEvidence.geoIpEligible(fastly, true, java.util.Collections.singleton(fastly.local)));
        eq(false, CdnEvidence.geoIpEligible(fastly, false, java.util.Collections.singleton(fastly.local)));
        eq(false, CdnEvidence.geoIpEligible(fastly, true, java.util.Collections.singleton(CdnEvidence.address("192.168.1.3"))));
        close(state, START + 700, "0x4", AKAMAI, "104.116.243.121:443", 0, true);
        eq(CdnEvidence.Provider.AKAMAI, state.observation(START + 700).attribution.provider);
        close(state, START + 800, "0x4", APPLE, "17.253.117.136:443", 1, true);
        eq(null, state.observation(START + 800).attribution.provider);
        eq(false, state.observation(START + 800).directCandidate);
        // UID/PID, session boundary and time reject stale observations.
        state.context(2, PID, true, START + 900);
        eq(null, state.observation(START + 900));
        close(state, START + 800, "0x5", FASTLY, "146.75.115.6:443", 0, true);
        eq(null, state.observation(START + 900));
        close(state, START + 1000, "0x3", FASTLY, "146.75.115.6:443", 0, true);
        eq(null, state.observation(START + 1000));
        state.accept(line(START + 1000, UID + 1, PID, "ConnectionRequest.cpp:2140 <W> [0x5] host: '" + FASTLY +
            "' connection state: STATE_CONNECTED, Socket state: CONNECTED, Proxy state: 0, SSL state: SSL negotiation finished successfully"), START + 1000);
        accept(state, START + 1000, "ConnectionRequest.cpp:2141 <W> [0x5] remote address: 146.75.115.6:443 | local address: 192.168.1.2:50500");
        eq(null, state.observation(START + 1000));
        // A provider-domain connection needs a matching media request pointer, not merely its hostname.
        close(state, START + 1100, "0x6", "edge.fastly.net", "146.75.115.6:443", 0, true);
        eq(null, state.observation(START + 1100));
        accept(state, START + 1101, "ConnectionRequest.cpp:2188 <W> [0x6] req(0xaa):: id=0 cancelled");
        accept(state, START + 1102, "Request.cpp:375 <W> [0xaa] 'https://edge.fastly.net/itunes-assets/HLSAppleVideo211/test.m4s?token=PRIVATE' Error state.");
        eq("associated_hls_request", state.observation(START + 1102).mediaEvidence);
        check(state.observation(START + 1102).directCandidate);
        eq(null, state.observation(START + 1102 + CdnConnectionState.MAX_AGE_MS));
        eq("observation_expired", state.reason());
        close(state, START + 1200, "0x7", FASTLY, "146.75.115.6:443", 0, true);
        state.clear(START + 1300, "network_changed");
        eq(null, state.observation(START + 1300));
        state.context(3, -1, false, START + 1400);
        close(state, START + 1500, "0x8", APPLE, "17.253.117.136:443", 0, true);
        eq(null, state.observation(START + 1500));
        return fastly;
    }

    private static CdnEvidence.Location mappingsAndPresentation(CdnConnectionState.Observation observation) throws Exception {
        CdnPopMappings mappings = new CdnPopMappings(path -> Files.readString(Paths.get("app/assets", path)));
        CdnEvidence.Location singapore = mappings.resolve(CdnEvidence.Provider.FASTLY, "SIN", true);
        check(singapore != null);
        eq(null, mappings.resolve(CdnEvidence.Provider.FASTLY, "SIN", false));
        eq(null, mappings.resolve(CdnEvidence.Provider.AKAMAI, "SIN", true));
        eq(null, mappings.resolve(CdnEvidence.Provider.APPLE, "zzzzz", true));
        eq(null, mappings.resolve(CdnEvidence.Provider.APPLE, "jposa", true));
        eq(null, mappings.resolve(CdnEvidence.Provider.APPLE, "krsel", true));
        eq("台北", mappings.resolve(CdnEvidence.Provider.APPLE, "twtpe", true).place(Locale.SIMPLIFIED_CHINESE));
        eq("CDN · Fastly · Singapore", CdnPresentation.line(observation, singapore, Locale.ENGLISH));
        eq("CDN · Fastly · 新加坡", CdnPresentation.line(observation, singapore, Locale.SIMPLIFIED_CHINESE));
        eq(null, CdnPresentation.line(observation, null, Locale.ENGLISH));
        eq(null, CdnPresentation.line(null, singapore, Locale.ENGLISH));
        eq(460, HudStyle.WIDTH);
        eq(240, HudStyle.MIN_HEIGHT);
        eq(264, HudStyle.CDN_MIN_HEIGHT);
        eq(8, HudStyle.CDN_TOP_MARGIN);
        eq(16, HudStyle.CDN_LINE_HEIGHT);
        eq(12, HudStyle.CDN_TEXT_SIZE);
        return singapore;
    }

    private static String response(String ip, int family) {
        return "{\"ipAddress\":\"" + ip + "\",\"ipVersion\":" + family
            + ",\"countryCode\":\"SG\",\"cityName\":\"Singapore\",\"countryName\":\"Singapore\",\"isProxy\":false}";
    }

    private static void geoIpPresentation(CdnConnectionState.Observation observation) throws Exception {
        CdnPopMappings mappings = new CdnPopMappings(path -> Files.readString(Paths.get("app/assets", path)));
        String json = "{\"ipAddress\":\"146.75.115.6\",\"ipVersion\":4,\"countryCode\":\"JP\","
            + "\"countryName\":\"Japan\",\"cityName\":\"Chiyoda City\",\"regionName\":\"Tōkyō\",\"isProxy\":false}";
        CdnEvidence.Location raw = FreeIpApiClient.decode(json, PEER).location;
        CdnEvidence.Location tokyo = mappings.localize(raw);
        eq("CDN · Fastly · Tokyo", CdnPresentation.line(observation, tokyo, Locale.ENGLISH));
        eq("CDN · Fastly · 东京", CdnPresentation.line(observation, tokyo, Locale.SIMPLIFIED_CHINESE));
        eq("Chiyoda City", tokyo.city);
        eq("Tōkyō", tokyo.region);
        eq("Japan", tokyo.country);
        eq("JP", tokyo.countryCode);
        eq("freeipapi", tokyo.source);
        eq(CdnEvidence.Confidence.LOW, tokyo.confidence);
        eq(true, tokyo.estimated);
        eq(tokyo, mappings.localize(raw));

        CdnEvidence.Location city = mappings.localize(FreeIpApiClient.decode(
            json.replace("Chiyoda City", "Osaka"), PEER).location);
        eq("Osaka", city.place(Locale.ENGLISH));
        eq("大阪", city.place(Locale.SIMPLIFIED_CHINESE));
        eq("Tōkyō", city.region);
        CdnEvidence.Location region = mappings.localize(FreeIpApiClient.decode(
            json.replace("\"Chiyoda City\"", "null"), PEER).location);
        eq("东京", region.place(Locale.SIMPLIFIED_CHINESE));
        CdnEvidence.Location normalized = mappings.localize(FreeIpApiClient.decode(
            json.replace("Chiyoda City", "  MONTREAL  ").replace("\"JP\"", "\"CA\""), PEER).location);
        eq("Montréal", normalized.place(Locale.ENGLISH));
        eq("蒙特利尔", normalized.place(Locale.SIMPLIFIED_CHINESE));

        CdnEvidence.Location unknown = mappings.localize(FreeIpApiClient.decode(
            json.replace("Tōkyō", "Unmapped administrative region"), PEER).location);
        eq("Japan", unknown.place(Locale.ENGLISH));
        eq("日本", unknown.place(Locale.SIMPLIFIED_CHINESE));
        eq("Chiyoda City", unknown.city);
        eq("Unmapped administrative region", unknown.region);
        CdnEvidence.Location otherCountry = mappings.localize(FreeIpApiClient.decode(
            json.replace("\"JP\"", "\"US\""), PEER).location);
        eq("United States", otherCountry.place(Locale.ENGLISH));
        eq("美国", otherCountry.place(Locale.SIMPLIFIED_CHINESE));
        eq(null, mappings.resolve(CdnEvidence.Provider.APPLE, "jposa", true));
        eq(null, mappings.localize(null));

        Path directory = Files.createTempDirectory("atv-geoip-display-test-");
        SessionLog log = new SessionLog(directory.toFile(), () -> START + 600, () -> 1000);
        log.start(SessionLog.json("app_version", "1.3.0"), new CropState(UID, START).snapshot(START));
        log.cdn("location_changed", observation, tokyo);
        log.stop(true, "user_stop");
        JSONObject exported = new JSONObject(Files.readAllLines(log.latest().toPath()).get(2)).getJSONObject("data");
        eq("Chiyoda City", exported.getString("city"));
        eq("Tōkyō", exported.getString("region"));
        eq("Japan", exported.getString("country"));
        eq("JP", exported.getString("country_code"));
        eq("freeipapi", exported.getString("location_source"));
        eq("LOW", exported.getString("location_confidence"));
        eq(true, exported.getBoolean("estimated"));
    }
    private static void http() throws Exception {
        String valid = response("146.75.115.6", 4);
        check(FreeIpApiClient.decode(valid, PEER).success);
        check(FreeIpApiClient.decode(valid, PEER).location.estimated);
        eq(null, FreeIpApiClient.decode(valid.replace("false", "true"), PEER).location);
        eq(false, FreeIpApiClient.decode(valid.replace("146.75.115.6", "146.75.115.7"), PEER).success);
        eq(false, FreeIpApiClient.decode(valid.replace("\"ipVersion\":4", "\"ipVersion\":\"4\""), PEER).success);
        eq(false, FreeIpApiClient.decode(valid.replace("\"ipVersion\":4", "\"ipVersion\":4,\"ipVersion\":4"), PEER).success);
        eq(false, FreeIpApiClient.decode(valid.replace("\"SG\"", "'SG'"), PEER).success);
        eq(false, FreeIpApiClient.decode(valid + " {}", PEER).success);
        check(FreeIpApiClient.decode(response("2600:140e:3:1b::b81c:7ae", 6),
            CdnEvidence.address("2600:140e:3:1b:0:0:b81c:7ae")).success);
        eq(60_000L, FreeIpApiClient.httpFailure(429, null, START).cooldown);
        eq(120_000L, FreeIpApiClient.httpFailure(429, "120", START).cooldown);
        eq(true, FreeIpApiClient.httpFailure(503, "0", START).persistent);
        eq(30_000L, FreeIpApiClient.httpFailure(503, null, START).cooldown);
        eq(30_000L, FreeIpApiClient.httpFailure(500, null, START).cooldown);
        AtomicInteger opens = new AtomicInteger();
        try (FreeIpApiClient client = new FreeIpApiClient(url -> {
            opens.incrementAndGet();
            eq("https://free.freeipapi.com/api/v1/json/146.75.115.6", url.toString());
            return new MockConnection(url, 200, valid);
        })) {
            eq(false, client.lookup(PEER, () -> false).success);
            eq(0, opens.get());
            check(client.lookup(PEER, () -> true).success);
            eq(1, opens.get());
            eq(false, client.lookup(CdnEvidence.address("198.18.0.1"), () -> true).success);
            eq(1, opens.get());
        }
        for (int status : new int[]{301, 302, 429, 503}) {
            try (FreeIpApiClient client = new FreeIpApiClient(url -> new MockConnection(url, status, valid))) {
                eq(false, client.lookup(PEER, () -> true).success);
            }
        }
        try (FreeIpApiClient client = new FreeIpApiClient(url -> new MockConnection(url, 200, "x".repeat(32769)))) {
            eq(false, client.lookup(PEER, () -> true).success);
        }
        try (FreeIpApiClient client = new FreeIpApiClient(url -> new MockConnection(url, 200, valid) {
            @Override public int getResponseCode() throws java.io.IOException { throw new java.net.SocketTimeoutException(); }
        })) {
            eq(30_000L, client.lookup(PEER, () -> true).cooldown);
        }
        CountDownLatch disconnected = new CountDownLatch(1);
        AtomicInteger stalledCalls = new AtomicInteger();
        try (FreeIpApiClient client = new FreeIpApiClient(url -> new MockConnection(url, 200, valid) {
            @Override public int getResponseCode() throws java.io.IOException {
                stalledCalls.incrementAndGet();
                try {
                    if (!disconnected.await(10, TimeUnit.SECONDS)) throw new AssertionError("Deadline did not disconnect mock");
                } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
                throw new java.net.SocketTimeoutException();
            }
            @Override public void disconnect() { disconnected.countDown(); }
        })) {
            long start = System.nanoTime();
            eq(30_000L, client.lookup(PEER, () -> true).cooldown);
            check(TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start) >= 4500);
            eq(1, stalledCalls.get());
        }
    }
    private static class MockConnection extends HttpsURLConnection {
        private final int status;
        private final byte[] body;
        MockConnection(URL url, int status, String body) { super(url); this.status = status; this.body = body.getBytes(StandardCharsets.UTF_8); }
        @Override public int getResponseCode() throws java.io.IOException {
            eq(false, getInstanceFollowRedirects());
            eq(5000, getReadTimeout());
            eq(5000, getConnectTimeout());
            eq("identity", getRequestProperty("Accept-Encoding"));
            eq("application/json", getRequestProperty("Accept"));
            return status;
        }
        @Override public long getContentLengthLong() { return body.length; }
        @Override public InputStream getInputStream() { return new ByteArrayInputStream(body); }
        @Override public void disconnect() { }
        @Override public boolean usingProxy() { return false; }
        @Override public void connect() { throw new AssertionError("Mock must never connect"); }
        @Override public String getCipherSuite() { return ""; }
        @Override public Certificate[] getLocalCertificates() { return null; }
        @Override public Certificate[] getServerCertificates() { return null; }
    }
    private static final class Store implements GeoIpResolver.Store {
        volatile Map<String, GeoIpResolver.Entry> values = new HashMap<>();
        volatile long cooldown;
        @Override public Map<String, GeoIpResolver.Entry> load() { return new HashMap<>(values); }
        @Override public void save(Map<String, GeoIpResolver.Entry> entries) { values = new HashMap<>(entries); }
        @Override public void clear() { values = new HashMap<>(); }
        @Override public long cooldown() { return cooldown; }
        @Override public void cooldown(long utc) { cooldown = utc; }
    }
    private static void cacheAndConsent() throws Exception {
        AtomicLong wall = new AtomicLong(START), elapsed = new AtomicLong(10000);
        AtomicInteger calls = new AtomicInteger(), cancels = new AtomicInteger();
        CountDownLatch started = new CountDownLatch(1), release = new CountDownLatch(1);
        Store store = new Store();
        GeoIpResolver.Lookup mock = new GeoIpResolver.Lookup() {
            @Override public GeoIpResolver.Result lookup(InetAddress address, GeoIpResolver.Gate gate) {
                calls.incrementAndGet();
                if (calls.get() == 1) {
                    started.countDown();
                    try { release.await(5, TimeUnit.SECONDS); } catch (InterruptedException ignored) { }
                }
                return FreeIpApiClient.decode(response(address.getHostAddress(), 4), address);
            }
            @Override public void cancel() { cancels.incrementAndGet(); }
        };
        try (GeoIpResolver resolver = new GeoIpResolver(store, mock, wall::get, elapsed::get, false)) {
            for (int i = 0; i < 100; i++) eq(null, resolver.resolve(PEER));
            eq(0, calls.get());
            resolver.consent(true);
            resolver.resolve(PEER);
            check(started.await(5, TimeUnit.SECONDS));
            for (int i = 0; i < 100; i++) eq(null, resolver.resolve(PEER));
            eq(1, calls.get());
            resolver.consent(false);
            release.countDown();
            check(cancels.get() > 0);
            eq(null, resolver.resolve(PEER));
            eq(0, store.values.size());
            elapsed.addAndGet(2000);
            resolver.consent(true);
            await(() -> resolver.resolve(PEER) != null);
            eq(2, calls.get());
            for (int i = 0; i < 100; i++) check(resolver.resolve(PEER) != null);
            eq(2, calls.get());
            eq(1, store.values.size());
            check(!store.values.containsKey(PEER.getHostAddress()));
            resolver.invalidate();
            check(resolver.resolve(PEER) != null);
        }
        try (GeoIpResolver restored = new GeoIpResolver(store, mock, wall::get, elapsed::get, true)) {
            check(restored.resolve(PEER) != null);
            eq(2, calls.get());
            wall.addAndGet(GeoIpResolver.POSITIVE_TTL);
            elapsed.addAndGet(GeoIpResolver.POSITIVE_TTL);
            await(() -> restored.resolve(PEER) != null);
            eq(3, calls.get());
            restored.consent(false);
            eq(0, store.values.size());
        }
        AtomicInteger failures = new AtomicInteger();
        GeoIpResolver.Lookup failing = new GeoIpResolver.Lookup() {
            @Override public GeoIpResolver.Result lookup(InetAddress address, GeoIpResolver.Gate gate) {
                failures.incrementAndGet();
                return FreeIpApiClient.httpFailure(429, "60", wall.get());
            }
            @Override public void cancel() { }
        };
        try (GeoIpResolver resolver = new GeoIpResolver(store, failing, wall::get, elapsed::get, true)) {
            resolver.resolve(PEER);
            await(() -> store.cooldown > wall.get());
            eq(1, failures.get());
            resolver.resolve(CdnEvidence.address("17.253.117.136"));
            eq(1, failures.get());
            wall.addAndGet(60_000);
            elapsed.addAndGet(60_000);
            resolver.resolve(PEER);
            eq(1, failures.get()); // five-minute negative cache
            resolver.resolve(CdnEvidence.address("17.253.117.136"));
            await(() -> failures.get() == 2);
        }
    }
    private static void export(CdnConnectionState.Observation observation, CdnEvidence.Location location) throws Exception {
        Path directory = Files.createTempDirectory("atv-cdn-test-");
        SessionLog log = new SessionLog(directory.toFile(), () -> START + 600, () -> 1000);
        log.start(SessionLog.json("app_version", "1.2.0"), new CropState(UID, START).snapshot(START));
        log.cdn("media_observed", observation, location);
        log.cdn("network_changed", null, null);
        log.stop(true, "user_stop");
        String raw = Files.readString(log.latest().toPath());
        check(!raw.contains("146.75.115.6") && !raw.contains(FASTLY) && !raw.contains("PRIVATE"));
        JSONObject event = new JSONObject(raw.split("\\R")[2]);
        eq("cdn_observation", event.getString("type"));
        eq("Fastly", event.getJSONObject("data").getString("provider"));
        eq("LOW", event.getJSONObject("data").getString("provider_confidence"));
        eq(false, event.getJSONObject("data").getBoolean("estimated"));
    }
    public static void main(String[] args) throws Exception {
        attributionAndAddresses();
        CdnConnectionState.Observation observation = connectionLifecycle();
        CdnEvidence.Location location = mappingsAndPresentation(observation);
        geoIpPresentation(observation);
        http();
        cacheAndConsent();
        export(observation, location);
        System.out.println("CDN attribution, connection lifecycle, POP, V6 presentation, mocked HTTPS, cache/consent and JSONL tests passed.");
    }
}
