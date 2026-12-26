package com.atvdiagnostics;

import org.json.JSONObject;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.IOException;
import java.net.InetAddress;
import java.net.URL;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.text.ParsePosition;
import java.text.SimpleDateFormat;
import java.util.Arrays;
import java.util.Date;
import java.util.Locale;
import java.util.TimeZone;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import javax.net.ssl.HttpsURLConnection;

/** Adapted from Presto's FreeIpApiClient and GeoIpCooldown (Apache-2.0). */
final class FreeIpApiClient implements GeoIpResolver.Lookup, AutoCloseable {
    private static final int DEADLINE_MS = 5000, MAX_BODY = 32 * 1024;
    interface ConnectionFactory { HttpsURLConnection open(URL url) throws IOException; }
    private final ConnectionFactory factory;
    private final ScheduledExecutorService timer = Executors.newSingleThreadScheduledExecutor();
    private volatile HttpsURLConnection inFlight;
    FreeIpApiClient(ConnectionFactory factory) { this.factory = factory; }

    @Override public GeoIpResolver.Result lookup(InetAddress address, GeoIpResolver.Gate gate) {
        if (!CdnEvidence.publicAddress(address) || !gate.allowed()) return GeoIpResolver.Result.failure(0, false);
        long deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(DEADLINE_MS);
        HttpsURLConnection connection = null;
        ScheduledFuture<?> timeout = null;
        try {
            URL url = new URL("https://free.freeipapi.com/api/v1/json/" + address.getHostAddress());
            connection = factory.open(url);
            inFlight = connection;
            connection.setInstanceFollowRedirects(false);
            connection.setConnectTimeout(DEADLINE_MS);
            connection.setReadTimeout(DEADLINE_MS);
            connection.setUseCaches(false);
            connection.setRequestProperty("Accept", "application/json");
            connection.setRequestProperty("Accept-Encoding", "identity");
            connection.setRequestProperty("User-Agent", "ATV-Diagnostics/1.2.0");
            connection.setRequestProperty("Connection", "close");
            HttpsURLConnection call = connection;
            timeout = timer.schedule(call::disconnect, DEADLINE_MS, TimeUnit.MILLISECONDS);
            if (!gate.allowed()) return GeoIpResolver.Result.failure(0, false);
            int status = connection.getResponseCode();
            if (status != 200) return httpFailure(status, connection.getHeaderField("Retry-After"), System.currentTimeMillis());
            long length = connection.getContentLengthLong();
            String encoding = connection.getContentEncoding();
            if (length > MAX_BODY || (encoding != null && !"identity".equalsIgnoreCase(encoding))) return GeoIpResolver.Result.failure(0, false);
            ByteArrayOutputStream body = new ByteArrayOutputStream();
            try (InputStream input = connection.getInputStream()) {
                byte[] buffer = new byte[4096];
                while (body.size() < MAX_BODY) {
                    if (!gate.allowed() || System.nanoTime() >= deadline) return GeoIpResolver.Result.failure(30_000, false);
                    int count = input.read(buffer, 0, Math.min(buffer.length, MAX_BODY - body.size()));
                    if (count < 0) break;
                    body.write(buffer, 0, count);
                }
            }
            if (body.size() == MAX_BODY && length != MAX_BODY || System.nanoTime() >= deadline)
                return GeoIpResolver.Result.failure(30_000, false);
            String response = StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(body.toByteArray())).toString();
            return decode(response, address);
        } catch (IOException | RuntimeException error) {
            return GeoIpResolver.Result.failure(30_000, false);
        } finally {
            if (timeout != null) timeout.cancel(false);
            if (connection != null) connection.disconnect();
            inFlight = null;
        }
    }
    @Override public void cancel() {
        HttpsURLConnection connection = inFlight;
        if (connection != null && !timer.isShutdown()) timer.execute(connection::disconnect);
    }
    @Override public void close() { cancel(); timer.shutdown(); }

    static GeoIpResolver.Result decode(String input, InetAddress address) {
        try {
            JSONObject json = GeoIpJson.parse(input);
            if (json == null) return GeoIpResolver.Result.failure(0, false);
            Object rawAddress = json.opt("ipAddress"), family = json.opt("ipVersion");
            InetAddress returned = rawAddress instanceof String ? CdnEvidence.address((String) rawAddress) : null;
            if (!address.equals(returned) || !(family instanceof Integer)
                    || (Integer) family != (address.getAddress().length == 4 ? 4 : 6)) return GeoIpResolver.Result.failure(0, false);
            String country = countryCode(json.opt("countryCode"));
            if (country == null) return GeoIpResolver.Result.failure(0, false);
            if (Boolean.TRUE.equals(json.opt("isProxy"))) return new GeoIpResolver.Result(null, true, 0, false);
            return new GeoIpResolver.Result(new CdnEvidence.Location(place(json.opt("cityName")), place(json.opt("regionName")),
                country, place(json.opt("countryName")), null, "freeipapi", CdnEvidence.Confidence.LOW, true), true, 0, false);
        } catch (Exception ignored) { return GeoIpResolver.Result.failure(0, false); }
    }
    static String countryCode(Object value) {
        if (!(value instanceof String) || !((String) value).matches("[A-Za-z]{2}")) return null;
        String code = ((String) value).toUpperCase(Locale.ROOT);
        return Arrays.asList(Locale.getISOCountries()).contains(code) ? code : null;
    }
    static String place(Object value) {
        if (!(value instanceof String)) return null;
        String text = ((String) value).trim();
        if (text.isEmpty() || text.length() > 128 || text.chars().anyMatch(Character::isISOControl)
                || Arrays.asList("-", "n/a", "null", "unknown").contains(text.toLowerCase(Locale.ROOT))) return null;
        return text;
    }
    static GeoIpResolver.Result httpFailure(int status, String retry, long utc) {
        long delay = retryDelay(retry, utc);
        if (status == 429) return GeoIpResolver.Result.failure(delay > 0 ? delay : 60_000, true);
        if (status == 503 && delay >= 0) return GeoIpResolver.Result.failure(delay, true);
        return GeoIpResolver.Result.failure(status >= 500 && status <= 599 ? 30_000 : 0, false);
    }
    private static long retryDelay(String header, long utc) {
        if (header == null) return -1;
        String value = header.trim();
        if (value.matches("[0-9]+")) {
            try { return Math.multiplyExact(Long.parseLong(value), 1000); }
            catch (ArithmeticException | NumberFormatException e) { return Long.MAX_VALUE; }
        }
        if (value.length() > 40) return -1;
        for (String pattern : new String[] {"EEE, dd MMM yyyy HH:mm:ss 'GMT'", "EEEE, dd-MMM-yy HH:mm:ss 'GMT'", "EEE MMM d HH:mm:ss yyyy"}) {
            SimpleDateFormat format = new SimpleDateFormat(pattern, Locale.UK);
            format.setTimeZone(TimeZone.getTimeZone("GMT"));
            format.setLenient(false);
            ParsePosition position = new ParsePosition(0);
            Date date = format.parse(value, position);
            if (date != null && position.getIndex() == value.length()) return Math.max(0, date.getTime() - utc);
        }
        return -1;
    }
}
