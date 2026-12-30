package com.chetra.goldsignal.control;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;

/** Firebase REST for the admin (email + password sign-in). Same project as Gold Signal. */
final class Fb {
    static final String API_KEY = "AIzaSyAAOWWyEWFwMdv6Qw0WaOyS_lYriZiPm80";
    static final String DB_URL = "https://gold-signal-license-default-rtdb.asia-southeast1.firebasedatabase.app";
    static final String ADMIN_EMAIL = "admin@goldsignal.app";

    private Fb() { }

    static SharedPreferences p(Context c) { return c.getSharedPreferences("admin", Context.MODE_PRIVATE); }

    static boolean signedIn(Context c) { return !p(c).getString("refresh", "").isEmpty(); }

    static void signOut(Context c) { p(c).edit().clear().apply(); }

    /** create = true: first time, makes the admin account. Returns null or an error message. */
    static String signIn(Context c, String password, boolean create) {
        try {
            JSONObject b = new JSONObject().put("email", ADMIN_EMAIL).put("password", password).put("returnSecureToken", true);
            String url = "https://identitytoolkit.googleapis.com/v1/accounts:" + (create ? "signUp" : "signInWithPassword") + "?key=" + API_KEY;
            JSONObject r = new JSONObject(http("POST", url, b.toString(), false));
            save(c, r.getString("idToken"), r.getString("refreshToken"), r.optString("expiresIn", "3600"));
            return null;
        } catch (Exception e) {
            String m = String.valueOf(e.getMessage());
            if (m.contains("EMAIL_EXISTS")) return "គណនី admin មានរួចហើយ · សូមចុច «ចូល»";
            if (m.contains("INVALID") || m.contains("PASSWORD")) return "ពាក្យសម្ងាត់មិនត្រឹមត្រូវ";
            if (m.contains("WEAK_PASSWORD")) return "ពាក្យសម្ងាត់ខ្លីពេក (យ៉ាងតិច 6 តួ)";
            if (m.contains("TOO_MANY")) return "ព្យាយាមច្រើនដងពេក · សូមរង់ចាំបន្តិច";
            return "មិនអាចភ្ជាប់ server: " + m;
        }
    }

    private static void save(Context c, String id, String refresh, String exp) {
        p(c).edit().putString("idTok", id).putString("refresh", refresh)
                .putLong("idExp", System.currentTimeMillis() + 1000L * Long.parseLong(exp)).apply();
    }

    static synchronized String token(Context c) throws Exception {
        SharedPreferences s = p(c);
        if (s.getLong("idExp", 0) > System.currentTimeMillis() + 60_000) return s.getString("idTok", "");
        JSONObject r = new JSONObject(http("POST", "https://securetoken.googleapis.com/v1/token?key=" + API_KEY,
                "grant_type=refresh_token&refresh_token=" + s.getString("refresh", ""), true));
        save(c, r.getString("id_token"), r.getString("refresh_token"), r.optString("expires_in", "3600"));
        return r.getString("id_token");
    }

    static String db(Context c, String method, String path, String body) throws Exception {
        return http(method, DB_URL + path + ".json?auth=" + token(c), body, false);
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
        if (code >= 400) throw new java.io.IOException(res);
        return res;
    }
}
