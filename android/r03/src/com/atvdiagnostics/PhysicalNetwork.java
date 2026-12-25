package com.atvdiagnostics;

import android.content.Context;
import android.net.ConnectivityManager;
import android.net.LinkProperties;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.TrafficStats;
import android.os.SystemClock;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileReader;
import java.io.IOException;
import java.util.HashMap;
import java.util.Map;
import java.util.TreeMap;

/** Sample physical interfaces individually. Never add VPN and physical counters. */
final class PhysicalNetwork {
    private final ConnectivityManager connectivity;
    private final Map<String, Counter> previous = new HashMap<>();

    PhysicalNetwork(Context context) {
        connectivity = context.getSystemService(ConnectivityManager.class);
    }

    private static final class Interface {
        String path;
        boolean physicalTransport;
        boolean defaultRoute;
    }

    static final class Counter {
        final String source, identity;
        final long bytes, elapsed;
        Counter(String source, String identity, long bytes, long elapsed) {
            this.source = source;
            this.identity = identity;
            this.bytes = bytes;
            this.elapsed = elapsed;
        }
    }

    static JSONObject interval(Counter previous, Counter current) {
        Long duration = null, delta = null;
        String issue = current == null ? "counter_unavailable" : "baseline";
        if (previous != null && current != null) {
            if (!current.source.equals(previous.source)
                    || !java.util.Objects.equals(current.identity, previous.identity))
                issue = "counter_source_or_interface_changed";
            else if (current.elapsed <= previous.elapsed || current.bytes < previous.bytes)
                issue = "counter_or_clock_reset";
            else {
                duration = current.elapsed - previous.elapsed;
                delta = current.bytes - previous.bytes;
                issue = duration > 10000 ? "long_interval" : null;
            }
        }
        return SessionLog.json("interval_ms", duration, "rx_delta_bytes", delta,
            "rx_mbps", delta == null ? null : delta * 8.0 / duration / 1000, "issue", issue);
    }

    static boolean physical(String name, String path, boolean physicalTransport) {
        if (!name.matches("[A-Za-z0-9_.-]+") || name.matches("(?i)(tun|tap|lo$|dummy|p2p|ap[0-9]|veth|br[0-9]|ifb|gre|ip6?_|erspan).*"))
            return false;
        if (path != null && path.startsWith("/sys/devices/virtual/")) return false;
        return physicalTransport || (path != null && path.startsWith("/sys/devices/") && path.contains("/net/"));
    }

    private Map<String, Interface> interfaces() {
        Map<String, Interface> candidates = new TreeMap<>();
        try {
            for (Network network : connectivity.getAllNetworks()) {
                NetworkCapabilities caps = connectivity.getNetworkCapabilities(network);
                LinkProperties links = connectivity.getLinkProperties(network);
                if (caps == null || links == null || links.getInterfaceName() == null
                    || caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)
                    || !(caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)
                        || caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET))) continue;
                Interface item = candidates.computeIfAbsent(links.getInterfaceName(), key -> new Interface());
                item.physicalTransport = true;
                item.defaultRoute |= links.getRoutes().stream().anyMatch(route -> route.isDefaultRoute());
            }
        } catch (RuntimeException ignored) { }
        try {
            File[] links = new File("/sys/class/net").listFiles();
            if (links != null) for (File link : links)
                candidates.computeIfAbsent(link.getName(), key -> new Interface());
        } catch (RuntimeException ignored) { }
        for (Map.Entry<String, Interface> entry : candidates.entrySet()) {
            try {
                entry.getValue().path = new File("/sys/class/net", entry.getKey()).getCanonicalPath();
            } catch (IOException | RuntimeException ignored) { }
        }
        return candidates;
    }

    private static Long kernelCounter(String name) {
        // Prefer the same counter used by R06 when accessible to this application UID.
        try (BufferedReader reader = new BufferedReader(new FileReader("/proc/net/dev"))) {
            String line;
            while ((line = reader.readLine()) != null) {
                int colon = line.indexOf(':');
                if (colon > 0 && name.equals(line.substring(0, colon).trim())) {
                    long bytes = Long.parseLong(line.substring(colon + 1).trim().split("\\s+")[0]);
                    return bytes >= 0 ? bytes : null;
                }
            }
        } catch (IOException | RuntimeException ignored) { }
        try (BufferedReader reader = new BufferedReader(new FileReader(
                "/sys/class/net/" + name + "/statistics/rx_bytes"))) {
            long bytes = Long.parseLong(reader.readLine().trim());
            return bytes >= 0 ? bytes : null;
        } catch (IOException | RuntimeException ignored) { }
        return null;
    }

    JSONObject sample() {
        JSONArray readings = new JSONArray();
        Map<String, Counter> next = new HashMap<>();
        String selected = null;
        int activeCount = 0;
        for (Map.Entry<String, Interface> entry : interfaces().entrySet()) {
            String name = entry.getKey();
            Interface item = entry.getValue();
            if (!physical(name, item.path, item.physicalTransport)) continue;
            if (item.defaultRoute) {
                selected = name;
                activeCount++;
            }
            String source = "kernel_rx_bytes";
            long utcStart = System.currentTimeMillis();
            long start = SystemClock.elapsedRealtime();
            Long bytes = kernelCounter(name);
            if (bytes == null) {
                source = "traffic_stats_interface";
                utcStart = System.currentTimeMillis();
                start = SystemClock.elapsedRealtime();
                try {
                    long value = TrafficStats.getRxBytes(name); // Public since API 31.
                    if (value >= 0) bytes = value;
                } catch (RuntimeException | LinkageError ignored) { }
            }
            long end = SystemClock.elapsedRealtime();
            long utcEnd = System.currentTimeMillis();
            long time = start + (end - start) / 2;
            Counter current = null;
            if (bytes != null) {
                current = new Counter(source, item.path, bytes, time);
                next.put(name, current);
            }
            readings.put(SessionLog.json("interface", name, "sysfs_path", item.path,
                "physical_transport", item.physicalTransport, "default_route", item.defaultRoute,
                "source", bytes == null ? null : source,
                "rx_bytes", bytes, "sample_utc", SessionLog.utc(utcStart + (utcEnd - utcStart) / 2),
                "sample_start_utc", SessionLog.utc(utcStart), "sample_end_utc", SessionLog.utc(utcEnd),
                "elapsed_realtime_ms", time, "read_duration_ms", end - start,
                "receive_interval", interval(previous.get(name), current)));
        }
        previous.clear();
        previous.putAll(next);
        return SessionLog.json("scope", "device_physical_interface_rx", "interfaces", readings,
            "selected_interface", activeCount == 1 ? selected : null,
            "selection_issue", activeCount == 1 ? null :
                activeCount == 0 ? "no_physical_default" : "multiple_physical_defaults");
    }

    void reset() { previous.clear(); }
}
