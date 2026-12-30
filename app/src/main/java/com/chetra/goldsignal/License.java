package com.chetra.goldsignal;

import android.annotation.SuppressLint;
import android.content.Context;
import android.content.SharedPreferences;
import android.os.Build;
import android.provider.Settings;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;

/**
 * Activation code: entered once, bound to one device, can be paused from the Gold Signal Control app.
 * Firebase Realtime Database over REST (anonymous sign-in), no SDK.
 *   /codes/CODE = {active, note, created, device, deviceName, boundAt}
 */
final class License {
    static final String API_KEY = "AIzaSyAAOWWyEWFwMdv6Qw0WaOyS_lYriZiPm80";
    static final String DB_URL = "https://gold-signal-license-default-rtdb.asia-southeast1.firebasedatabase.app";            // https://xxx.firebasedatabase.app
    static final long GRACE_MS = 24 * 3600_000L;              // offline: keep working 1 day
    static final long CHECK_MS = 30 * 60_000L;                // online check every 30 min

    private License() { }

    static SharedPreferences p(Context c) { return c.getSharedPreferences("lic", Context.MODE_PRIVATE); }

    @SuppressLint("HardwareIds")
    static String deviceId(Context c) {
        String id = Settings.Secure.getString(c.getContentResolver(), Settings.Secure.ANDROID_ID);
        return id == null ? "unknown" : id;
    }

    static String deviceName() { return Build.MANUFACTURER + " " + Build.MODEL; }

    static String clean(String code) {
        return code == null ? "" : code.toUpperCase(java.util.Locale.US).replaceAll("[^A-Z0-9]", "");
    }

    /** Local decision only (no network): may the app run right now? */
    static boolean ok(Context c) {
        SharedPreferences s = p(c);
        if (s.getString("code", "").isEmpty()) return false;
        if (!s.getString("lock", "").isEmpty()) return false;
        return System.currentTimeMillis() - s.getLong("lastOk", 0) <= GRACE_MS;
    }

    static String reason(Context c) {
        SharedPreferences s = p(c);
        if (s.getString("code", "").isEmpty()) return "";
        String l = s.getString("lock", "");
        if (!l.isEmpty()) return l;
        if (System.currentTimeMillis() - s.getLong("lastOk", 0) > GRACE_MS)
            return "មិនបានភ្ជាប់ internet លើស 1 ថ្ងៃ · សូមបើក internet ហើយបើក app ម្តងទៀត";
        return "";
    }

    /** Online check when due (or forced). Returns ok(c) afterwards. Call off the main thread. */
    static boolean check(Context c, boolean force) {
        SharedPreferences s = p(c);
        String code = s.getString("code", "");
        if (code.isEmpty()) return false;
        if (!force && System.currentTimeMillis() - s.getLong("lastCheck", 0) < CHECK_MS) return ok(c);
        try {
            String tok = token(c);
            String body = http("GET", DB_URL + "/codes/" + code + ".json?auth=" + tok, null);
            s.edit().putLong("lastCheck", System.currentTimeMillis()).apply();
            if (body == null || body.trim().equals("null")) {
                lock(c, "លេខកូដនេះត្រូវបានលុប · សូមទាក់ទងម្ចាស់ app");
            } else {
                JSONObject o = new JSONObject(body);
                if (!o.optBoolean("active", false)) lock(c, "លេខកូដនេះត្រូវបានផ្អាក · សូមទាក់ទងម្ចាស់ app");
                else if (!deviceId(c).equals(o.optString("device", ""))) lock(c, "លេខកូដនេះកំពុងប្រើលើឧបករណ៍ផ្សេង");
                else s.edit().putString("lock", "").putLong("lastOk", System.currentTimeMillis()).apply();
            }
        } catch (Exception e) {
            // offline or server error: keep the grace period
        }
        return ok(c);
    }

    private static void lock(Context c, String why) {
        p(c).edit().putString("lock", why).apply();
    }

    /** Enter a code: binds it to this device (the previous device is pushed out). Returns null or an error. */
    static String activate(Context c, String raw) {
        String code = clean(raw);
        if (code.length() < 6) return "លេខកូដខ្លីពេក";
        try {
            String tok = token(c);
            String body = http("GET", DB_URL + "/codes/" + code + ".json?auth=" + tok, null);
            if (body == null || body.trim().equals("null")) return "លេខកូដមិនត្រឹមត្រូវ";
            JSONObject o = new JSONObject(body);
            if (!o.optBoolean("active", false)) return "លេខកូដនេះត្រូវបានផ្អាក";
            JSONObject up = new JSONObject();
            up.put("device", deviceId(c));
            up.put("deviceName", deviceName());
            up.put("boundAt", new JSONObject().put(".sv", "timestamp"));
            http("PATCH", DB_URL + "/codes/" + code + ".json?auth=" + tok, up.toString());
            long now = System.currentTimeMillis();
            p(c).edit().putString("code", code).putString("lock", "")
                    .putLong("lastOk", now).putLong("lastCheck", now).apply();
            return null;
        } catch (java.io.IOException e) {
            return "មិនអាចភ្ជាប់ server · សូមពិនិត្យ internet";
        } catch (Exception e) {
            return "មានបញ្ហា: " + e.getClass().getSimpleName();
        }
    }

    // ---------- Firebase auth (anonymous) ----------

    private static synchronized String token(Context c) throws Exception {
        SharedPreferences s = p(c);
        long now = System.currentTimeMillis();
        String id = s.getString("idTok", "");
        if (!id.isEmpty() && s.getLong("idExp", 0) > now + 60_000) return id;
        String rt = s.getString("refresh", "");
        JSONObject r;
        if (!rt.isEmpty()) {
            try {
                r = new JSONObject(http("POST", "https://securetoken.googleapis.com/v1/token?key=" + API_KEY,
                        "grant_type=refresh_token&refresh_token=" + rt, true));
                s.edit().putString("idTok", r.getString("id_token")).putString("refresh", r.getString("refresh_token"))
                        .putLong("idExp", now + 1000L * Long.parseLong(r.optString("expires_in", "3600"))).apply();
                return r.getString("id_token");
            } catch (Exception ignored) { }
        }
        r = new JSONObject(http("POST", "https://identitytoolkit.googleapis.com/v1/accounts:signUp?key=" + API_KEY,
                "{\"returnSecureToken\":true}"));
        s.edit().putString("idTok", r.getString("idToken")).putString("refresh", r.getString("refreshToken"))
                .putLong("idExp", now + 1000L * Long.parseLong(r.optString("expiresIn", "3600"))).apply();
        return r.getString("idToken");
    }

    static String http(String method, String url, String body) throws Exception {
        return http(method, url, body, false);
    }

    static String http(String method, String url, String body, boolean form) throws Exception {
        HttpURLConnection h = (HttpURLConnection) new URL(url).openConnection();
        h.setConnectTimeout(15000);
        h.setReadTimeout(15000);
        if ("PATCH".equals(method)) {
            h.setRequestMethod("POST");
            h.setRequestProperty("X-HTTP-Method-Override", "PATCH");
        } else h.setRequestMethod(method);
        if (body != null) {
            h.setDoOutput(true);
            h.setRequestProperty("Content-Type", form ? "application/x-www-form-urlencoded" : "application/json");
            try (OutputStream os = h.getOutputStream()) { os.write(body.getBytes(StandardCharsets.UTF_8)); }
        }
        int code = h.getResponseCode();
        InputStream in = code >= 400 ? h.getErrorStream() : h.getInputStream();
        ByteArrayOutputStream bo = new ByteArrayOutputStream();
        if (in != null) {
            byte[] buf = new byte[4096];
            int n;
            while ((n = in.read(buf)) > 0) bo.write(buf, 0, n);
            in.close();
        }
        String res = bo.toString("UTF-8");
        if (code == 401 || code == 403) throw new SecurityException("denied " + code + " " + res);
        if (code >= 400) throw new java.io.IOException("HTTP " + code + " " + res);
        return res;
    }
}
