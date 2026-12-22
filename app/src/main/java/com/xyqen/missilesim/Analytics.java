package com.xyqen.missilesim;

import android.content.Context;
import android.content.SharedPreferences;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.os.Build;
import android.util.DisplayMetrics;
import android.view.WindowManager;

import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.TimeZone;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * XYQEN Missile Sim analytics -> analytics.
 *
 * Posts the exact same payload shape the analytics web beacon sends to
 * POST https://example.com/api/track, so app sessions sit in
 * analytics alongside web sessions:
 *   - no event_type        -> pageview row (site=xyqen-missilesim-android,
 *                             path=/app/<screen>)
 *   - event_type=<custom>  -> event row (label in event_label)
 *   - event_type=_pageleave/_heartbeat -> updates time-on-page for the
 *                             latest pageview of session+path
 *
 * Privacy hard limits (same as analytics web): event metadata only.
 * NEVER keystrokes, form contents, passwords, message text, payment
 * data, search query text, or page content. Anonymous random device
 * UUID in app storage (not IMEI/serial/advertising ID). Toggleable in
 * Settings ("Share app analytics with analytics", default on).
 *
 * Delivery: events are appended to a persisted on-disk queue and
 * flushed in the background; failures keep the queue for next launch /
 * foreground. Analytics never blocks the UI and never crashes the app.
 */
public class Analytics {

    private static final String ENDPOINT = "https://example.com/api/track";
    private static final String SITE = "xyqen-missilesim-android";
    public static final String APP_VERSION = "1.0";
    private static final int MAX_QUEUE = 500;

    private final Context ctx;
    private final SharedPreferences prefs;
    private final ExecutorService io = Executors.newSingleThreadExecutor();
    private final File queueFile;
    private String sessionId;
    private long sessionStartMs;
    private boolean flushing = false;
    private volatile int generation = 0;

    public Analytics(Context ctx, SharedPreferences prefs) {
        this.ctx = ctx.getApplicationContext();
        this.prefs = prefs;
        this.queueFile = new File(ctx.getFilesDir(), "analytics-queue.jsonl");
        newSession();
    }

    public boolean enabled() {
        return prefs.getBoolean("analytics_on", true);
    }

    public void setEnabled(boolean on) {
        prefs.edit().putBoolean("analytics_on", on).apply();
        generation++;
        if (!on) {
            // Drop anything queued but unsent when the user opts out.
            io.execute(() -> { try { queueFile.delete(); } catch (Exception ignored) { } });
        }
    }

    public String deviceId() {
        String id = prefs.getString("analytics_device_id", "");
        if (id.isEmpty()) {
            id = UUID.randomUUID().toString();
            prefs.edit().putString("analytics_device_id", id).apply();
        }
        return id;
    }

    public boolean isReturning() {
        boolean seen = prefs.getBoolean("analytics_seen", false);
        if (!seen) prefs.edit().putBoolean("analytics_seen", true).apply();
        return seen;
    }

    public void newSession() {
        sessionId = UUID.randomUUID().toString().replace("-", "");
        sessionStartMs = System.currentTimeMillis();
    }

    /** After session_end is emitted, restart the clock so the next
     *  pause doesn't re-report cumulative duration. */
    public void resetSessionClock() {
        sessionStartMs = System.currentTimeMillis();
    }

    public long sessionDurationMs() {
        return Math.max(0, System.currentTimeMillis() - sessionStartMs);
    }

    public String sessionId() { return sessionId; }

    // ---------- event API ----------
    /** Screen view: pageview row, path=/app/<screen>. */
    public void screen(String screen, String title) {
        if (!enabled()) return;
        JSONObject p = base(screen, title);
        enqueue(p);
    }

    /** Custom event row. Label must be metadata only (no user text). */
    public void event(String screen, String type, String label) {
        if (!enabled()) return;
        JSONObject p = base(screen, "XYQEN Missile Sim Android");
        try {
            p.put("event_type", type);
            p.put("event_label", label == null ? "" : label);
        } catch (Exception ignored) { }
        enqueue(p);
    }

    /** Time-on-screen update for the latest pageview of session+path. */
    public void pageLeave(String screen, long timeMs) {
        if (!enabled()) return;
        JSONObject p = base(screen, "XYQEN Missile Sim Android");
        try {
            p.put("event_type", "_pageleave");
            p.put("time_ms", Math.max(0, timeMs));
            p.put("scroll_pct", 0);
        } catch (Exception ignored) { }
        enqueue(p);
    }

    public void heartbeat(String screen, long timeMs) {
        if (!enabled()) return;
        JSONObject p = base(screen, "XYQEN Missile Sim Android");
        try {
            p.put("event_type", "_heartbeat");
            p.put("time_ms", Math.max(0, timeMs));
            p.put("scroll_pct", 0);
        } catch (Exception ignored) { }
        enqueue(p);
    }

    // ---------- payload ----------
    private JSONObject base(String screen, String title) {
        JSONObject p = new JSONObject();
        try {
            DisplayMetrics dm = ctx.getResources().getDisplayMetrics();
            p.put("site", SITE);
            p.put("path", "/app/" + screen);
            p.put("title", title == null ? "XYQEN Missile Sim Android" : title);
            p.put("referrer", "android-app://com.xyqen.missilesim");
            p.put("entry_page", "/app/home");
            p.put("session_id", sessionId);
            p.put("is_returning", isReturning() ? 1 : 0);
            // dp units, matching web CSS pixels (physical px fragmented
            // analytics's screen-size breakdown)
            int wDp = Math.round(dm.widthPixels / dm.density);
            int hDp = Math.round(dm.heightPixels / dm.density);
            p.put("screen", wDp + "x" + hDp);
            p.put("viewport", wDp + "x" + hDp);
            p.put("pixel_ratio", dm.density);
            Locale loc = Locale.getDefault();
            p.put("language", loc.toLanguageTag());
            p.put("languages", loc.toLanguageTag());
            TimeZone tz = TimeZone.getDefault();
            p.put("timezone", tz.getID());
            p.put("tz_offset", -tz.getOffset(System.currentTimeMillis()) / 60000);
            p.put("conn_type", networkType());
            p.put("touch", 1);
            p.put("cpu_cores", Runtime.getRuntime().availableProcessors());
            long mem = Runtime.getRuntime().maxMemory() / (1024 * 1024 * 1024);
            if (mem > 0) p.put("device_memory", mem);
            p.put("gpu", deviceLabel());
            p.put("time_ms", 0);
            p.put("scroll_pct", 0);
            p.put("utm_source", "android-app");
            p.put("utm_medium", "missilesim-" + APP_VERSION);
            p.put("utm_campaign", "device-" + deviceId().substring(0, 8));
            // v4 explicit app fields (analytics stores them first-class;
            // older servers ignore unknown keys)
            p.put("platform", "android-app");
            p.put("app_version", APP_VERSION);
            p.put("device_id", deviceId());
            p.put("client_ts", System.currentTimeMillis());
            p.put("event_id", UUID.randomUUID().toString().replace("-", ""));
        } catch (Exception ignored) { }
        return p;
    }

    private String deviceLabel() {
        // Model + Android version ride in the gpu field, the beacon's
        // free-form device descriptor, so they show in analytics visitors.
        return (Build.MANUFACTURER + " " + Build.MODEL
                + " · Android " + Build.VERSION.RELEASE
                + " (API " + Build.VERSION.SDK_INT + ")"
                + " · XYQEN Missile Sim " + APP_VERSION).trim();
    }

    private String networkType() {
        try {
            ConnectivityManager cm = (ConnectivityManager)
                    ctx.getSystemService(Context.CONNECTIVITY_SERVICE);
            if (cm == null) return "";
            Network n = cm.getActiveNetwork();
            if (n == null) return "offline";
            NetworkCapabilities caps = cm.getNetworkCapabilities(n);
            if (caps == null) return "";
            if (caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)) return "wifi";
            if (caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR)) return "cellular";
            if (caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)) return "ethernet";
            if (caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) return "vpn";
            return "other";
        } catch (Exception e) {
            return "";
        }
    }

    public String userAgent() {
        return "Mozilla/5.0 (Linux; Android " + Build.VERSION.RELEASE + "; "
                + Build.MODEL + ") XYQEN-MissileSim/" + APP_VERSION
                + " (com.xyqen.missilesim; analytics)";
    }

    // ---------- queue + delivery ----------
    private void enqueue(JSONObject payload) {
        if (!enabled()) return;
        final String line = payload.toString();
        final int gen = generation;
        io.execute(() -> {
            if (gen != generation || !enabled()) return;
            try {
                List<String> lines = readQueue();
                lines.add(line);
                while (lines.size() > MAX_QUEUE) lines.remove(0);
                writeQueue(lines);
            } catch (Exception ignored) { }
            flushInternal();
        });
    }

    public void flush() {
        if (!enabled()) return;
        io.execute(this::flushInternal);
    }

    /** Let already-queued work finish, then stop the IO thread. */
    public void shutdown() {
        try { io.shutdown(); } catch (Exception ignored) { }
    }

    public int queuedCount() {
        try { return readQueue().size(); } catch (Exception e) { return 0; }
    }

    private synchronized void flushInternal() {
        if (flushing || !enabled()) return;
        flushing = true;
        try {
            List<String> lines = readQueue();
            if (lines.isEmpty()) return;
            // Batch first (<=50/request, analytics /api/track/batch);
            // fall back to single posts if batch is unavailable.
            List<String> remaining = new ArrayList<>();
            int i = 0;
            while (i < lines.size()) {
                int end = Math.min(lines.size(), i + 50);
                List<String> chunk = lines.subList(i, end);
                if (System.currentTimeMillis()
                        >= prefs.getLong("analytics_batch_retry_after", 0)
                        && postBatch(chunk)) {
                    i = end;
                } else {
                    boolean failed = false;
                    for (String line : chunk) {
                        if (failed) { remaining.add(line); continue; }
                        if (!post(line)) { failed = true; remaining.add(line); }
                    }
                    if (failed) {
                        remaining.addAll(lines.subList(end, lines.size()));
                        break;
                    }
                    i = end;
                }
            }
            writeQueue(remaining);
        } catch (Exception ignored) {
        } finally {
            flushing = false;
        }
    }

    private boolean postBatch(List<String> lines) {
        HttpURLConnection conn = null;
        try {
            StringBuilder body = new StringBuilder("{\"events\":[");
            for (int i = 0; i < lines.size(); i++) {
                if (i > 0) body.append(',');
                body.append(lines.get(i));
            }
            body.append("]}");
            conn = (HttpURLConnection) new URL(ENDPOINT + "/batch").openConnection();
            conn.setRequestMethod("POST");
            conn.setConnectTimeout(8000);
            conn.setReadTimeout(12000);
            conn.setDoOutput(true);
            conn.setRequestProperty("Content-Type", "application/json");
            conn.setRequestProperty("User-Agent", userAgent());
            byte[] bytes = body.toString().getBytes(StandardCharsets.UTF_8);
            conn.setFixedLengthStreamingMode(bytes.length);
            try (OutputStream os = conn.getOutputStream()) { os.write(bytes); }
            int code = conn.getResponseCode();
            if (code == 404 || code == 405) {
                // Older analytics without batch ingest: don't pay an extra
                // failed request on every flush; retry batch in 6h.
                prefs.edit().putLong("analytics_batch_retry_after",
                        System.currentTimeMillis() + 6L * 60L * 60L * 1000L).apply();
            }
            return code >= 200 && code < 300;
        } catch (Exception e) {
            return false;
        } finally {
            if (conn != null) conn.disconnect();
        }
    }

    private boolean post(String json) {
        HttpURLConnection conn = null;
        try {
            conn = (HttpURLConnection) new URL(ENDPOINT).openConnection();
            conn.setRequestMethod("POST");
            conn.setConnectTimeout(8000);
            conn.setReadTimeout(8000);
            conn.setDoOutput(true);
            conn.setRequestProperty("Content-Type", "application/json");
            conn.setRequestProperty("User-Agent", userAgent());
            byte[] body = json.getBytes(StandardCharsets.UTF_8);
            conn.setFixedLengthStreamingMode(body.length);
            try (OutputStream os = conn.getOutputStream()) { os.write(body); }
            int code = conn.getResponseCode();
            return code >= 200 && code < 300;
        } catch (Exception e) {
            return false;
        } finally {
            if (conn != null) conn.disconnect();
        }
    }

    private List<String> readQueue() throws Exception {
        List<String> out = new ArrayList<>();
        if (!queueFile.exists()) return out;
        try (BufferedReader br = new BufferedReader(new InputStreamReader(
                new FileInputStream(queueFile), StandardCharsets.UTF_8))) {
            String line;
            while ((line = br.readLine()) != null) {
                if (!line.trim().isEmpty()) out.add(line);
            }
        }
        return out;
    }

    private void writeQueue(List<String> lines) throws Exception {
        File tmp = new File(queueFile.getParent(), "analytics-queue.tmp");
        try (FileOutputStream fos = new FileOutputStream(tmp)) {
            for (String line : lines) {
                fos.write(line.getBytes(StandardCharsets.UTF_8));
                fos.write('\n');
            }
        }
        if (!tmp.renameTo(queueFile)) {
            try (FileOutputStream fos = new FileOutputStream(queueFile)) {
                for (String line : lines) {
                    fos.write(line.getBytes(StandardCharsets.UTF_8));
                    fos.write('\n');
                }
            }
            tmp.delete();
        }
    }
}
