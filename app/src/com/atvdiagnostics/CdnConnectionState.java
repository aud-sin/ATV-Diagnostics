package com.atvdiagnostics;

import java.net.InetAddress;
import java.net.URI;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Bounded, playback-scoped Luna connection observations; never retains URL or raw log text. */
final class CdnConnectionState {
    static final long MAX_AGE_MS = 30_000;
    private static final long GROUP_MS = 1_000;
    private static final Pattern HEADER = Pattern.compile("^\\s*(\\d{9,}\\.\\d+)\\s+(\\d+)\\s+(\\d+)\\s+\\d+\\s+[VDIWEFA]\\s+Luna\\s*:\\s*(.*)$");
    private static final Pattern CONNECTION = Pattern.compile("\\bConnectionRequest\\.cpp:\\d+\\s+<\\w>\\s+\\[(0x[0-9a-fA-F]+)\\]\\s*(.*)");
    private static final Pattern CLOSE = Pattern.compile("^Close connection to (\\S+)\\. State: (\\w+), proxyState: (\\d+),.*?reason: (\\w+).*?Socket: (\\w+), sslState: ([^,]+),.*?activity (\\d+) ms ago");
    private static final Pattern HOST = Pattern.compile("^host: '([^']+)' connection state: (\\w+), Socket state: (\\w+), Proxy state: (\\d+), SSL state: (.+)$");
    private static final Pattern ADDRESSES = Pattern.compile("^remote address: (\\S+) \\| local address: (\\S+)$");
    private static final Pattern REQUEST = Pattern.compile("\\bRequest\\.cpp:\\d+\\s+<\\w>\\s+\\[(0x[0-9a-fA-F]+)\\]\\s+'(https://[^'\\s]+)'");
    private static final Pattern QUEUE = Pattern.compile("^req\\((0x[0-9a-fA-F]+)\\):: id=\\d+ (\\w+)");
    private final int uid;
    private final Map<String, Connection> connections = new LinkedHashMap<>();
    private final Map<String, MediaRequest> requests = new LinkedHashMap<>();
    private final Map<String, Long> seenIds = new LinkedHashMap<>();
    private final Map<String, Long> previousContextIds = new LinkedHashMap<>();
    private long boundary, context = -1;
    private int pid = -1;
    private boolean playing;
    private Observation latest;
    private String latestId;
    private String reason = "initial";
    private long revision;

    static final class Observation {
        final long context, time;
        final String connectionState, mediaEvidence;
        final CdnEvidence.Attribution attribution;
        final InetAddress remote, local;
        final boolean directCandidate;
        // The current release logs contain no verified delivery POP code.
        final String popCode;
        final boolean verifiedPopDelivery;
        Observation(long context, long time, String state, String mediaEvidence, CdnEvidence.Attribution attribution,
                InetAddress remote, InetAddress local, boolean directCandidate, String popCode, boolean verifiedPopDelivery) {
            this.context = context; this.time = time; this.connectionState = state; this.mediaEvidence = mediaEvidence;
            this.attribution = attribution; this.remote = remote; this.local = local; this.directCandidate = directCandidate;
            this.popCode = popCode; this.verifiedPopDelivery = verifiedPopDelivery;
        }
    }
    private static final class MediaRequest {
        final String host;
        final long time;
        MediaRequest(String host, long time) { this.host = host; this.time = time; }
    }
    private static final class Connection {
        final String id;
        final long time;
        final String host;
        final boolean connected, proxyFree, closed;
        InetAddress remote, local;
        String request;
        boolean hostConfirmed;
        String publishedEvidence;
        Connection(String id, long time, String host, boolean connected, boolean proxyFree, boolean closed) {
            this.id = id; this.time = time; this.host = host; this.connected = connected; this.proxyFree = proxyFree; this.closed = closed;
        }
    }

    CdnConnectionState(int uid, long start) { this.uid = uid; boundary = start; }

    void context(long next, int nextPid, boolean active, long time) {
        context(next, nextPid, active, time, "playback_context_changed");
    }

    void context(long next, int nextPid, boolean active, long time, String why) {
        if (next != context || pid != nextPid || playing != active) {
            clear(time, why);
            if (pid != nextPid) previousContextIds.clear();
            context = next; pid = nextPid; playing = active;
        }
    }

    void clear(long time, String why) {
        // Native pointers can be reused. A close dump for a previously seen
        // connection just after a playback boundary needs fresh request evidence.
        for (String id : seenIds.keySet()) put(previousContextIds, id, time);
        seenIds.clear();
        connections.clear(); requests.clear(); latest = null; latestId = null;
        boundary = Math.max(boundary, time); reason = why; revision++;
    }

    Observation observation(long now) {
        if (latest != null && (now < latest.time || now - latest.time > MAX_AGE_MS)) {
            latest = null; latestId = null; reason = "observation_expired"; revision++;
        }
        return latest;
    }
    String reason() { return reason; }
    long revision() { return revision; }

    void accept(String line, long now) {
        if (!playing || !line.contains("Request.cpp:")) return;
        Matcher header = HEADER.matcher(line);
        if (!header.matches()) return;
        long time = Math.round(Double.parseDouble(header.group(1)) * 1000);
        if (time < boundary || time > now + 1000 || now - time > MAX_AGE_MS
                || Integer.parseInt(header.group(2)) != uid || Integer.parseInt(header.group(3)) != pid) return;
        connections.values().removeIf(c -> time - c.time > GROUP_MS);
        requests.values().removeIf(r -> time - r.time > MAX_AGE_MS);
        previousContextIds.values().removeIf(observed -> time - observed > MAX_AGE_MS);
        seenIds.values().removeIf(observed -> time - observed > MAX_AGE_MS);
        String message = header.group(4);
        Matcher request = REQUEST.matcher(message);
        if (request.find()) {
            String host = mediaHost(request.group(2));
            if (host == null) requests.remove(request.group(1));
            else {
                put(requests, request.group(1), new MediaRequest(host, time));
                for (Connection connection : connections.values())
                    if (request.group(1).equals(connection.request)) publish(connection);
            }
            return;
        }
        Matcher event = CONNECTION.matcher(message);
        if (!event.find()) return;
        String id = event.group(1), detail = event.group(2);
        put(seenIds, id, time);
        Matcher close = CLOSE.matcher(detail);
        if (close.find()) {
            String host = CdnEvidence.hostname(close.group(1));
            boolean connected = "STATE_CONNECTED".equals(close.group(2)) && "CONNECTED".equals(close.group(5))
                && "SSL negotiation finished successfully".equals(close.group(6))
                && "REQUEST_CANCELLED".equals(close.group(4));
            // The activity timestamp must also fall inside the current playback context.
            if (time - Long.parseLong(close.group(7)) < boundary) connected = false;
            if (id.equals(latestId) && latest != null && "recent_connected_snapshot".equals(latest.connectionState)) {
                latest = null; latestId = null; reason = "connection_closed"; revision++;
            }
            put(connections, id, new Connection(id, time, host, connected, "0".equals(close.group(3)), true));
            return;
        }
        Matcher host = HOST.matcher(detail);
        Connection connection = connections.get(id);
        if (host.matches()) {
            String name = CdnEvidence.hostname(host.group(1));
            boolean connected = "STATE_CONNECTED".equals(host.group(2)) && "CONNECTED".equals(host.group(3))
                && "SSL negotiation finished successfully".equals(host.group(5));
            if (connection == null) {
                // A standalone state record is a snapshot only. The known logs are close dumps.
                connection = new Connection(id, time, name, connected, "0".equals(host.group(4)), false);
                put(connections, id, connection);
            }
            connection.hostConfirmed = name != null && name.equals(connection.host) && connected == connection.connected
                && "0".equals(host.group(4)) == connection.proxyFree;
            return;
        }
        if (connection == null || time < connection.time || time - connection.time > GROUP_MS) return;
        Matcher addresses = ADDRESSES.matcher(detail);
        if (addresses.matches() && connection.hostConfirmed) {
            connection.remote = CdnEvidence.socketAddress(addresses.group(1));
            connection.local = CdnEvidence.socketAddress(addresses.group(2));
            publish(connection);
        }
        Matcher queue = QUEUE.matcher(detail);
        if (queue.matches()) {
            connection.request = queue.group(1);
            publish(connection);
        }
    }

    private void publish(Connection connection) {
        if (!connection.connected || !connection.hostConfirmed || connection.remote == null || connection.local == null
                || latest != null && connection.time < latest.time) return;
        MediaRequest request = requests.get(connection.request);
        boolean associated = request != null && request.host.equals(connection.host)
                && Math.abs(connection.time - request.time) <= GROUP_MS;
        if (!associated && previousContextIds.containsKey(connection.id)) return;
        // Exact observed media endpoints from R01/R02 HLSAppleVideo requests.
        // These qualify only as recent media-related hostname observations.
        boolean knownMediaHost = CdnEvidence.knownMediaHost(connection.host);
        if (!associated && !knownMediaHost) return;
        String mediaEvidence = associated ? "associated_hls_request" : "observed_media_hostname";
        if (mediaEvidence.equals(connection.publishedEvidence)) return;
        connection.publishedEvidence = mediaEvidence;
        CdnEvidence.Attribution attribution = connection.proxyFree
            ? CdnEvidence.identifyMediaPeer(connection.host, connection.remote) : CdnEvidence.identify(connection.host, null, null);
        latest = new Observation(context, connection.time, connection.closed ? "recent_closed" : "recent_connected_snapshot",
            mediaEvidence,
            attribution, connection.remote, connection.local,
            (associated || "presto_historical_verified_hls_peer".equals(attribution.source))
                && connection.proxyFree && CdnEvidence.publicAddress(connection.remote), null, false);
        latestId = connection.id;
        reason = "media_observed"; revision++;
    }

    private static String mediaHost(String url) {
        try {
            URI uri = URI.create(url);
            String path = uri.getPath();
            if (uri.getUserInfo() != null || path == null || !path.matches("/itunes-assets/HLSAppleVideo[0-9]*/.+\\.(?:m4s|mp4)")) return null;
            return CdnEvidence.hostname(uri.getHost());
        } catch (IllegalArgumentException e) { return null; }
    }
    private static <T> void put(Map<String, T> map, String key, T value) {
        if (map.size() >= 128 && !map.containsKey(key)) map.remove(map.keySet().iterator().next());
        map.put(key, value);
    }
}
