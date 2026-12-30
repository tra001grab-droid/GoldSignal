package com.chetra.goldsignal;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.Calendar;
import java.util.TimeZone;

/**
 * Same entry rules as XAUUSD_M5_Aggressive_Scalper_V3 (EMA 5/13 cross or pullback,
 * RSI 50 filter, M15 EMA 50/200 + ADX 16 trend filter, ATR SL/TP),
 * calculated on PAXG/USDT candles from Binance public market data.
 * It only reports signals; it never places trades.
 */
public class Strategy {

    static final int FAST = 5, SLOW = 13, RSI_P = 14, ATR_P = 14;
    static final int T_FAST = 50, T_SLOW = 200, ADX_P = 14;
    static final double BUY_RSI = 50, SELL_RSI = 50, MIN_ADX = 16;
    static final double SL_ATR = 1.5, TP_ATR = 1.8;

    static final String BASE =
            "https://data-api.binance.vision/api/v3/klines?symbol=";

    static class Bars {
        long[] t;
        double[] o, h, l, c;
        int n;
    }

    static class Result {
        boolean against;   // formula 5 signal that goes against the H1/H4 trend (still rings)
        long barTime;          // open time of the last CLOSED M5 bar
        double price;          // latest price
        int trend;             // 1 up, -1 down, 0 neutral
        double adx, rsi, atr, fast, slow;
        int signal;            // 1 buy, -1 sell, 0 none
        String kind = "";      // "cross" or "pullback"
        double sl, tp, slDist, tpDist;
        boolean marketOpen;
        String sym = "XAUUSD";
        String formula;        // null = V3, else f1..f4
        String note = "";      // 📷 warning (overstretched)
    }

    // ---------------- data ----------------
    private static final java.util.Map<String, Object[]> cache = new java.util.HashMap<>();

    /** Candles for a symbol from Binance or Yahoo. M15 is cached for 60 s. */
    static Bars fetch(Syms.Info s, String interval, int limit) throws Exception {
        String key = s.ticker + interval + limit;
        if (!"5m".equals(interval)) {
            synchronized (cache) {
                Object[] c = cache.get(key);
                if (c != null && System.currentTimeMillis() - (Long) c[1] < 60_000) return (Bars) c[0];
            }
        }
        Bars b;
        if (!s.yahoo) b = fetch(s.ticker, interval, limit);
        else if ("4h".equals(interval)) b = to4h(fetchYahoo(s.ticker, "1h", 100000, "200d"), limit);
        else b = fetchYahoo(s.ticker, interval, limit, null);
        if (!"5m".equals(interval)) {
            synchronized (cache) { cache.put(key, new Object[]{b, System.currentTimeMillis()}); }
        }
        return b;
    }

    private static String get(String url) throws Exception {
        HttpURLConnection con = (HttpURLConnection) new URL(url).openConnection();
        con.setConnectTimeout(15000);
        con.setReadTimeout(15000);
        con.setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 14) GoldSignal");
        try (InputStream in = con.getInputStream()) {
            ByteArrayOutputStream bo = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int r;
            while ((r = in.read(buf)) > 0) bo.write(buf, 0, r);
            return bo.toString("UTF-8");
        } finally {
            con.disconnect();
        }
    }

    /** Yahoo Finance chart API; the last element is the bar still forming. */
    /** Yahoo has no 4h candles: join 1h candles into 00/04/08/12/16/20 UTC blocks. */
    static Bars to4h(Bars h, int limit) {
        int n = h.n;
        long[] t = new long[n];
        double[] o = new double[n], hi = new double[n], lo = new double[n], c = new double[n];
        int k = -1;
        long cur = Long.MIN_VALUE;
        for (int i = 0; i < n; i++) {
            long blk = h.t[i] / 14_400_000L * 14_400_000L;
            if (blk != cur) {
                cur = blk;
                k++;
                t[k] = blk;
                o[k] = h.o[i];
                hi[k] = h.h[i];
                lo[k] = h.l[i];
            } else {
                hi[k] = Math.max(hi[k], h.h[i]);
                lo[k] = Math.min(lo[k], h.l[i]);
            }
            c[k] = h.c[i];
        }
        int cnt = k + 1, from = Math.max(0, cnt - limit);
        Bars b = new Bars();
        b.n = cnt - from;
        b.t = java.util.Arrays.copyOfRange(t, from, cnt);
        b.o = java.util.Arrays.copyOfRange(o, from, cnt);
        b.h = java.util.Arrays.copyOfRange(hi, from, cnt);
        b.l = java.util.Arrays.copyOfRange(lo, from, cnt);
        b.c = java.util.Arrays.copyOfRange(c, from, cnt);
        return b;
    }

    static Bars fetchYahoo(String ticker, String interval, int limit, String range) throws Exception {
        if (range == null) range = "5m".equals(interval) ? "5d" : "15m".equals(interval) ? "15d" : "60d";
        String js = get("https://query1.finance.yahoo.com/v8/finance/chart/"
                + java.net.URLEncoder.encode(ticker, "UTF-8") + "?interval=" + interval + "&range=" + range);
        JSONObject res = new JSONObject(js).getJSONObject("chart").getJSONArray("result").getJSONObject(0);
        JSONArray ts = res.getJSONArray("timestamp");
        JSONObject q = res.getJSONObject("indicators").getJSONArray("quote").getJSONObject(0);
        JSONArray o = q.getJSONArray("open"), h = q.getJSONArray("high"), l = q.getJSONArray("low"), c = q.getJSONArray("close");
        int n = ts.length();
        long[] tt = new long[n];
        double[] oo = new double[n], hh = new double[n], ll = new double[n], cc = new double[n];
        int k = 0;
        for (int i = 0; i < n; i++) {
            double cl = c.optDouble(i, Double.NaN), hi = h.optDouble(i, Double.NaN),
                    lo = l.optDouble(i, Double.NaN), op = o.optDouble(i, Double.NaN);
            if (Double.isNaN(cl) || Double.isNaN(hi) || Double.isNaN(lo)) continue;
            tt[k] = ts.getLong(i) * 1000L;
            oo[k] = Double.isNaN(op) ? cl : op;
            hh[k] = hi;
            ll[k] = lo;
            cc[k] = cl;
            k++;
        }
        int from = Math.max(0, k - limit);
        Bars b = new Bars();
        b.n = k - from;
        b.t = java.util.Arrays.copyOfRange(tt, from, k);
        b.o = java.util.Arrays.copyOfRange(oo, from, k);
        b.h = java.util.Arrays.copyOfRange(hh, from, k);
        b.l = java.util.Arrays.copyOfRange(ll, from, k);
        b.c = java.util.Arrays.copyOfRange(cc, from, k);
        return b;
    }

    /** Live spot price of gold (XAU) or silver (XAG) from gold-api.com. */
    static double fetchSpot(String metal) throws Exception {
        JSONObject o = new JSONObject(get("https://api.gold-api.com/price/" + metal));
        return o.getDouble("price");
    }

    static Bars fetch(String pair, String interval, int limit) throws Exception {
        {
            JSONArray a = new JSONArray(get(BASE + pair + "&interval=" + interval + "&limit=" + limit));
            Bars b = new Bars();
            b.n = a.length();
            b.t = new long[b.n];
            b.o = new double[b.n];
            b.h = new double[b.n];
            b.l = new double[b.n];
            b.c = new double[b.n];
            for (int i = 0; i < b.n; i++) {
                JSONArray k = a.getJSONArray(i);
                b.t[i] = k.getLong(0);
                b.o[i] = Double.parseDouble(k.getString(1));
                b.h[i] = Double.parseDouble(k.getString(2));
                b.l[i] = Double.parseDouble(k.getString(3));
                b.c[i] = Double.parseDouble(k.getString(4));
            }
            return b;
        }
    }

    // ---------------- indicators (MT5-style) ----------------
    static double[] ema(double[] x, int p) {
        double[] e = new double[x.length];
        if (x.length == 0) return e;
        double k = 2.0 / (p + 1);
        e[0] = x[0];
        for (int i = 1; i < x.length; i++) e[i] = x[i] * k + e[i - 1] * (1 - k);
        return e;
    }

    static double[] rsi(double[] c, int p) {
        double[] r = new double[c.length];
        if (c.length <= p) return r;
        double up = 0, dn = 0;
        for (int i = 1; i <= p; i++) {
            double d = c[i] - c[i - 1];
            if (d > 0) up += d; else dn -= d;
        }
        up /= p;
        dn /= p;
        r[p] = dn == 0 ? 100 : 100 - 100 / (1 + up / dn);
        for (int i = p + 1; i < c.length; i++) {
            double d = c[i] - c[i - 1];
            up = (up * (p - 1) + Math.max(d, 0)) / p;
            dn = (dn * (p - 1) + Math.max(-d, 0)) / p;
            r[i] = dn == 0 ? 100 : 100 - 100 / (1 + up / dn);
        }
        return r;
    }

    /** MT5 iATR: simple average of true range */
    static double[] atr(Bars b, int p) {
        double[] tr = new double[b.n];
        double[] a = new double[b.n];
        if (b.n == 0) return a;
        tr[0] = b.h[0] - b.l[0];
        for (int i = 1; i < b.n; i++) {
            tr[i] = Math.max(b.h[i], b.c[i - 1]) - Math.min(b.l[i], b.c[i - 1]);
        }
        double s = 0;
        for (int i = 0; i < b.n; i++) {
            s += tr[i];
            if (i >= p) s -= tr[i - p];
            if (i >= p - 1) a[i] = s / p;
        }
        return a;
    }

    /** MT5 standard ADX (exponential smoothing of +DI, -DI and DX) */
    static double[] adx(Bars b, int p) {
        int n = b.n;
        double[] pdiRaw = new double[n], ndiRaw = new double[n];
        for (int i = 1; i < n; i++) {
            double up = b.h[i] - b.h[i - 1];
            double dn = b.l[i - 1] - b.l[i];
            if (up < 0) up = 0;
            if (dn < 0) dn = 0;
            if (up > dn) dn = 0;
            else if (up < dn) up = 0;
            else { up = 0; dn = 0; }
            double tr = Math.max(b.h[i], b.c[i - 1]) - Math.min(b.l[i], b.c[i - 1]);
            pdiRaw[i] = tr != 0 ? 100 * up / tr : 0;
            ndiRaw[i] = tr != 0 ? 100 * dn / tr : 0;
        }
        double[] pdi = ema(pdiRaw, p), ndi = ema(ndiRaw, p);
        double[] dx = new double[n];
        for (int i = 0; i < n; i++) {
            double s = pdi[i] + ndi[i];
            dx[i] = s != 0 ? 100 * Math.abs(pdi[i] - ndi[i]) / s : 0;
        }
        return ema(dx, p);
    }

    // ---------------- rules ----------------
    static Result evaluate(String sym, boolean useTrend) throws Exception {
        Syms.Info si = Syms.get(sym);
        Bars m5 = fetch(si, "5m", 300);
        Bars m15 = fetch(si, "15m", 600);
        if (m5.n < 50 || m15.n < 250) throw new Exception("Not enough price data");

        int n = m5.n;
        int i1 = n - 2;   // last closed bar
        int i2 = n - 3;   // bar before it

        double[] f = ema(m5.c, FAST), s = ema(m5.c, SLOW);
        double[] r = rsi(m5.c, RSI_P), a = atr(m5, ATR_P);

        double[] tf = ema(m15.c, T_FAST), ts = ema(m15.c, T_SLOW), ad = adx(m15, ADX_P);
        int j = m15.n - 2;

        // trend must agree on the last 2 closed M15 bars (no flip-flopping)
        int t1 = trendAt(tf, ts, ad, j), t0 = trendAt(tf, ts, ad, j - 1);
        int trend = t1 == t0 ? t1 : 0;

        boolean bullCross = f[i2] <= s[i2] && f[i1] > s[i1];
        boolean bearCross = f[i2] >= s[i2] && f[i1] < s[i1];
        boolean bullPb = f[i1] > s[i1] && m5.c[i2] <= f[i2] && m5.c[i1] > f[i1];
        boolean bearPb = f[i1] < s[i1] && m5.c[i2] >= f[i2] && m5.c[i1] < f[i1];

        boolean buy = (bullCross || bullPb) && r[i1] >= BUY_RSI && (!useTrend || trend == 1);
        boolean sell = (bearCross || bearPb) && r[i1] <= SELL_RSI && (!useTrend || trend == -1);

        Result res = new Result();
        res.sym = sym;
        res.barTime = m5.t[i1];
        res.price = m5.c[n - 1];
        res.trend = trend;
        res.adx = ad[j];
        res.rsi = r[i1];
        res.atr = a[i1];
        res.fast = f[i1];
        res.slow = s[i1];
        res.marketOpen = marketOpen(sym, System.currentTimeMillis());

        double sd = a[i1] * SL_ATR, td = a[i1] * TP_ATR;
        res.slDist = sd;
        res.tpDist = td;
        if (buy) {
            res.signal = 1;
            res.kind = bullCross ? "cross" : "pullback";
            res.sl = res.price - sd;
            res.tp = res.price + td;
        } else if (sell) {
            res.signal = -1;
            res.kind = bearCross ? "cross" : "pullback";
            res.sl = res.price + sd;
            res.tp = res.price - td;
        }
        return res;
    }

    // ---------------- symbols ----------------
    static boolean isFx(String sym) { return Syms.get(sym).fx; }

    /** Binance pair used as the price source for each MT5 symbol. */
    static String pairFor(String sym) { return Syms.get(sym).source; }

    static int trendAt(double[] tf, double[] ts, double[] ad, int j) {
        if (ad[j] < MIN_ADX) return 0;
        if (tf[j] > ts[j]) return 1;
        if (tf[j] < ts[j]) return -1;
        return 0;
    }

    /** "SL 3667.80 · TP 3677.90" in MT5 prices, using the user's calibrated offset; null if not calibrated. */
    static String levels(android.content.SharedPreferences p, String sym, int sig) {
        double[] v = prices(p, sym, sig);
        if (v == null) return null;
        return "ចូល≈" + fmtPrice(sym, v[0])
                + "\nSL " + fmtPrice(sym, v[1])
                + " · TP " + fmtPrice(sym, v[2]);
    }

    /**
     * {entry, SL, TP} as MT5 prices if you enter now. Forex prices are close to MT5 already;
     * gold/silver need the user's calibration (offset) first. null if unknown.
     */
    static double[] prices(android.content.SharedPreferences p, String sym, int sig) {
        return prices(p, sym, sig, p.getFloat("sld", 0), p.getFloat("tpd", 0));
    }

    static double[] prices(android.content.SharedPreferences p, String sym, int sig, double sl, double tp) {
        if (sig == 0) return null;
        String k = "off_" + sym;
        double off;
        if (p.contains(k)) off = p.getFloat(k, 0);                 // user calibrated
        else if (p.contains("aoff_" + sym)) off = p.getFloat("aoff_" + sym, 0);  // live spot price
        else if (Syms.get(sym).fx) off = 0;
        else return null;
        double e = p.getFloat("price", 0) + off;
        if (e <= 0) return null;
        return new double[]{e, sig > 0 ? e - sl : e + sl, sig > 0 ? e + tp : e - tp};
    }

    static String fmtPrice(String sym, double v) {
        return String.format(java.util.Locale.US, "%." + Syms.get(sym).digits + "f", v);
    }

    /** A price distance: pips for forex, price units ($) for the rest. */
    static String dist(String sym, double d) {
        Syms.Info i = Syms.get(sym);
        return i.fx
                ? String.format(java.util.Locale.US, "%.1f pips", d / i.pip)
                : "$" + fmtPrice(sym, d);
    }

    /** Money moved by that distance at 0.01 lot. */
    static double money001(String sym, double d, double price) { return Syms.money(sym, d, 0.01, price); }

    static boolean marketOpen(String sym, long ms) {
        return Syms.get(sym).crypto || goldMarketOpen(ms);
    }

    /** Spot gold is closed from Friday 21:00 to Sunday 23:00 UTC (PAXG keeps trading). */
    static boolean goldMarketOpen(long ms) {
        Calendar c = Calendar.getInstance(TimeZone.getTimeZone("UTC"));
        c.setTimeInMillis(ms);
        int d = c.get(Calendar.DAY_OF_WEEK);
        int h = c.get(Calendar.HOUR_OF_DAY);
        if (d == Calendar.SATURDAY) return false;
        if (d == Calendar.SUNDAY && h < 23) return false;
        if (d == Calendar.FRIDAY && h >= 21) return false;
        return true;
    }
}
