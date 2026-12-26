package com.atvdiagnostics;

import java.net.InetAddress;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.LongSupplier;

/** Adapted from Presto's GeoIpFoundation and GeoIpStorage (Apache-2.0). */
final class GeoIpResolver implements AutoCloseable {
    static final long POSITIVE_TTL = 86_400_000, NEGATIVE_TTL = 300_000, START_INTERVAL = 2_000;
    static final int CAPACITY = 256;
    interface Store {
        Map<String, Entry> load();
        void save(Map<String, Entry> values);
        void clear();
        long cooldown();
        void cooldown(long utc);
    }
    interface Lookup {
        Result lookup(InetAddress address, Gate gate);
        void cancel();
    }
    interface Gate { boolean allowed(); }
    static final class Entry {
        final CdnEvidence.Location location;
        final long acquired;
        final long elapsedExpiry;
        Entry(CdnEvidence.Location location, long acquired, long elapsedExpiry) {
            this.location = location; this.acquired = acquired; this.elapsedExpiry = elapsedExpiry;
        }
    }
    static final class Result {
        final CdnEvidence.Location location;
        final boolean success;
        final long cooldown;
        final boolean persistent;
        Result(CdnEvidence.Location location, boolean success, long cooldown, boolean persistent) {
            this.location = location; this.success = success; this.cooldown = cooldown; this.persistent = persistent;
        }
        static Result failure(long delay, boolean persist) { return new Result(null, false, delay, persist); }
    }
    private final Store store;
    private final Lookup lookup;
    private final LongSupplier wall, elapsed;
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private final Map<String, Entry> positive = new LinkedHashMap<>(16, .75f, true);
    private final Map<String, Long> negative = new LinkedHashMap<>(16, .75f, true);
    private boolean enabled, closed, busy;
    private InetAddress target;
    private long generation, lastStart = Long.MIN_VALUE / 2, cooldownElapsed, cooldownUtc;
    private long activeGeneration;

    GeoIpResolver(Store store, Lookup lookup, LongSupplier wall, LongSupplier elapsed, boolean allowed) {
        this.store = store; this.lookup = lookup; this.wall = wall; this.elapsed = elapsed;
        enabled = allowed;
        cooldownUtc = store.cooldown();
        if (enabled) {
            positive.putAll(store.load());
            trim(positive);
        } else store.clear();
    }

    synchronized void consent(boolean allowed) {
        if (closed || enabled == allowed) return;
        enabled = allowed;
        invalidate();
        if (!allowed) {
            positive.clear(); negative.clear();
            store.clear();
        }
    }

    synchronized void invalidate() {
        target = null;
        generation++;
        if (busy) lookup.cancel();
    }

    synchronized CdnEvidence.Location resolve(InetAddress address) {
        if (!enabled || closed || !CdnEvidence.publicAddress(address)) {
            if (target != null) invalidate();
            return null;
        }
        if (!address.equals(target)) {
            invalidate();
            target = address;
        }
        String key = key(address);
        long now = wall.getAsLong(), monotonic = elapsed.getAsLong();
        Entry entry = positive.get(key);
        if (entry != null) {
            if (now >= entry.acquired && now - entry.acquired < POSITIVE_TTL && monotonic < entry.elapsedExpiry)
                return entry.location;
            positive.remove(key);
            store.save(new HashMap<>(positive));
        }
        if (busy || negative.getOrDefault(key, 0L) > monotonic || now < cooldownUtc
                || monotonic < cooldownElapsed || monotonic - lastStart < START_INTERVAL) return null;
        busy = true;
        activeGeneration = generation;
        long token = generation;
        worker.execute(() -> run(address, key, token));
        return null;
    }

    private synchronized boolean allowed(InetAddress address, long token) {
        return enabled && !closed && token == generation && address.equals(target);
    }

    private void run(InetAddress address, String key, long token) {
        Result result = null;
        try {
            synchronized (this) {
                if (!allowed(address, token)) return;
                lastStart = elapsed.getAsLong();
            }
            result = lookup.lookup(address, () -> allowed(address, token));
        } catch (RuntimeException e) {
            result = Result.failure(30_000, false);
        } finally {
            synchronized (this) {
                if (result != null && allowed(address, token)) {
                    long now = wall.getAsLong(), monotonic = elapsed.getAsLong();
                    if (result.success) {
                        positive.put(key, new Entry(result.location, now, deadline(monotonic, POSITIVE_TTL)));
                        trim(positive);
                        store.save(new HashMap<>(positive));
                    } else {
                        negative.put(key, deadline(monotonic, NEGATIVE_TTL));
                        trim(negative);
                        cooldownElapsed = Math.max(cooldownElapsed, deadline(monotonic, result.cooldown));
                        if (result.persistent) {
                            cooldownUtc = Math.max(cooldownUtc, deadline(now, result.cooldown));
                            store.cooldown(cooldownUtc);
                        }
                    }
                }
                if (activeGeneration == token) busy = false;
            }
        }
    }
    static long deadline(long start, long duration) {
        return start > Long.MAX_VALUE - duration ? Long.MAX_VALUE : start + duration;
    }
    private static void trim(Map<?, ?> map) {
        while (map.size() > CAPACITY) map.remove(map.keySet().iterator().next());
    }
    // Key the cache by a digest of the canonical address bytes, retaining no full IP in storage.
    static String key(InetAddress address) {
        try {
            byte[] digest = java.security.MessageDigest.getInstance("SHA-256").digest(address.getAddress());
            StringBuilder key = new StringBuilder();
            String hex = "0123456789abcdef";
            for (byte value : digest) key.append(hex.charAt((value & 255) >>> 4)).append(hex.charAt(value & 15));
            return key.toString();
        } catch (java.security.NoSuchAlgorithmException e) { throw new IllegalStateException(e); }
    }
    @Override public synchronized void close() {
        closed = true;
        invalidate();
        worker.shutdownNow();
    }
}
