package com.chetra.goldsignal;

import java.util.Calendar;
import java.util.TimeZone;

/**
 * Extra signal formulas for XAUUSD and EURUSD (all on CLOSED candles, Binance data):
 *  1  London Breakout  - M15, Asian range 00:00-07:00 UTC, first close outside it 07:00-11:00 UTC
 *  2  Trend Pullback   - H4 EMA50/200 trend, H1 dips to EMA20 and closes back with the trend, 1:2
 *  3  Supertrend H1    - ATR 10 x 3 direction flip, 1:2
 *  4  Donchian H1      - close breaks the 20-bar high/low, SL 2 ATR, 1:2
 */
class Formulas {

    static final String[] IDS = {"f1", "f2", "f3", "f4", "f5"};
    static final String[] NAMES = {"1 London Breakout", "2 Trend H1", "3 Supertrend H1", "4 Donchian H1", "5 MA 20/50 H1"};
    static final String[] SHORT = {"London", "Trend", "Supertrend", "Donchian", "MA Cross"};
    static final String[] SYMS = Syms.names();

    static boolean supports(String sym) { return Syms.ALL.containsKey(sym); }

    /** How often to re-check a formula. London only matters 07:00-11:15 UTC. */
    static boolean due(String id, long lastMs, long now) {
        if ("f1".equals(id)) {
            java.util.Calendar c = java.util.Calendar.getInstance(java.util.TimeZone.getTimeZone("UTC"));
            c.setTimeInMillis(now);
            int h = c.get(java.util.Calendar.HOUR_OF_DAY), m = c.get(java.util.Calendar.MINUTE);
            boolean window = (h >= 7 && h < 11) || (h == 11 && m < 15);
            return window && now - lastMs >= 60_000;
        }
        return now - lastMs >= ("1h".equals(tf) ? 5 * 60_000 : 60_000);
    }

    static int index(String id) {
        for (int i = 0; i < IDS.length; i++) if (IDS[i].equals(id)) return i;
        return -1;
    }

    /** How long a signal stays "current" after its candle closed. */
    /** Signal timeframe chosen in the app: "5m", "15m" or "1h" (default). */
    static volatile String tf = "1h";

    static long tfMs(String t) { return "5m".equals(t) ? 300_000L : "15m".equals(t) ? 900_000L : 3_600_000L; }

    static String trendTf(String t) { return "5m".equals(t) ? "15m" : "15m".equals(t) ? "1h" : "4h"; }

    static String label(String t) { return "5m".equals(t) ? "M5" : "15m".equals(t) ? "M15" : "H1"; }

    /** London uses M5 bars on M5, otherwise M15. */
    static String londonTf() { return "5m".equals(tf) ? "5m" : "15m"; }

    static long life(String id) { return "f1".equals(id) ? tfMs(londonTf()) : tfMs(tf); }

    static Strategy.Result evaluate(String sym, String id) throws Exception {
        Syms.Info si = Syms.get(sym);
        Strategy.Result r;
        switch (id) {
            case "f1": r = london(si); break;
            case "f2": r = trendPullback(si); break;
            case "f3": r = supertrend(si); break;
            case "f5": r = maCross(si); break;
            default: r = donchian(si); break;
        }
        r.sym = sym;
        r.formula = id;
        r.marketOpen = Strategy.marketOpen(sym, System.currentTimeMillis());
        if (r.signal != 0) {
            r.sl = r.signal > 0 ? r.price - r.slDist : r.price + r.slDist;
            r.tp = r.signal > 0 ? r.price + r.tpDist : r.price - r.tpDist;
        }
        return r;
    }

    // ---------- 1. London breakout (M15) ----------
    static Strategy.Result london(Syms.Info si) throws Exception {
        String lt = londonTf();
        Strategy.Bars b = Strategy.fetch(si, lt, "5m".equals(lt) ? 400 : 200);
        Strategy.Result r = new Strategy.Result();
        int n = b.n, i = n - 2;                // last closed bar
        int need = "5m".equals(lt) ? 60 : 20;
        r.price = b.c[n - 1];
        r.barTime = b.t[i];
        r.kind = "London";
        double[] a = Strategy.atr(b, 14);
        r.atr = a[i];
        Calendar c = Calendar.getInstance(TimeZone.getTimeZone("UTC"));
        c.setTimeInMillis(b.t[i]);
        int h = c.get(Calendar.HOUR_OF_DAY);
        if (h < 7 || h >= 11) return r;
        // the day's Asian range 00:00-07:00 UTC
        c.set(Calendar.HOUR_OF_DAY, 0);
        c.set(Calendar.MINUTE, 0);
        c.set(Calendar.SECOND, 0);
        c.set(Calendar.MILLISECOND, 0);
        long d0 = c.getTimeInMillis(), d7 = d0 + 7 * 3600_000L;
        double hi = -1e18, lo = 1e18;
        int cnt = 0;
        for (int k = 0; k < n; k++) {
            if (b.t[k] >= d0 && b.t[k] < d7) {
                hi = Math.max(hi, b.h[k]);
                lo = Math.min(lo, b.l[k]);
                cnt++;
            }
        }
        if (cnt < need) return r;
        // first close outside the range today
        for (int k = 0; k < i; k++) {
            if (b.t[k] >= d7 && (b.c[k] > hi || b.c[k] < lo)) return r;   // already broke earlier
        }
        double mid = (hi + lo) / 2;
        if (b.c[i] > hi) {
            r.signal = 1;
            r.slDist = Math.max(b.c[i] - mid, a[i]);
        } else if (b.c[i] < lo) {
            r.signal = -1;
            r.slDist = Math.max(mid - b.c[i], a[i]);
        }
        r.tpDist = r.slDist * 1.5;
        return r;
    }

    // ---------- 2. H4 trend + H1 pullback to EMA20 ----------
    static Strategy.Result trendPullback(Syms.Info si) throws Exception {
        Strategy.Bars h4 = Strategy.fetch(si, trendTf(tf), 400);
        Strategy.Bars h1 = Strategy.fetch(si, tf, 300);
        Strategy.Result r = new Strategy.Result();
        int n = h1.n, i = n - 2, j = h4.n - 2;
        r.price = h1.c[n - 1];
        r.barTime = h1.t[i];
        r.kind = "Trend " + label(tf);
        double[] f4 = Strategy.ema(h4.c, 50), s4 = Strategy.ema(h4.c, 200);
        double[] e20 = Strategy.ema(h1.c, 20), a = Strategy.atr(h1, 14);
        r.atr = a[i];
        int trend = f4[j] > s4[j] && h4.c[j] > f4[j] ? 1 : f4[j] < s4[j] && h4.c[j] < f4[j] ? -1 : 0;
        r.trend = trend;
        boolean bull = trend > 0 && h1.l[i] <= e20[i] && h1.c[i] > e20[i] && h1.c[i] > h1.o[i];
        boolean bear = trend < 0 && h1.h[i] >= e20[i] && h1.c[i] < e20[i] && h1.c[i] < h1.o[i];
        if (bull) r.signal = 1;
        else if (bear) r.signal = -1;
        r.slDist = 1.5 * a[i];
        r.tpDist = 2 * r.slDist;
        return r;
    }

    // ---------- 3. Supertrend (10, 3) on H1 ----------
    static Strategy.Result supertrend(Syms.Info si) throws Exception {
        Strategy.Bars b = Strategy.fetch(si, tf, 300);
        Strategy.Result r = new Strategy.Result();
        int n = b.n, i = n - 2;
        r.price = b.c[n - 1];
        r.barTime = b.t[i];
        r.kind = "Supertrend";
        double[] a = Strategy.atr(b, 10);
        double[] line = new double[n];
        int[] dir = new int[n];
        double up = 0, dn = 0;
        for (int k = 10; k < n; k++) {
            double m = (b.h[k] + b.l[k]) / 2;
            double bu = m + 3 * a[k], bd = m - 3 * a[k];
            up = (k == 10 || bu < up || b.c[k - 1] > up) ? bu : up;
            dn = (k == 10 || bd > dn || b.c[k - 1] < dn) ? bd : dn;
            int d = dir[k - 1] == 0 ? 1 : dir[k - 1];
            if (d < 0 && b.c[k] > up) d = 1;
            else if (d > 0 && b.c[k] < dn) d = -1;
            dir[k] = d;
            line[k] = d > 0 ? dn : up;
        }
        r.trend = dir[i];
        double ai = Strategy.atr(b, 14)[i];
        r.atr = ai;
        if (dir[i] != dir[i - 1] && dir[i - 1] != 0) r.signal = dir[i];
        double gap = Math.abs(b.c[i] - line[i]);
        r.slDist = Math.min(Math.max(gap, ai), 3 * ai);
        r.tpDist = 2 * r.slDist;
        return r;
    }

    // ---------- 4. Donchian 20 breakout on H1 ----------
    static Strategy.Result donchian(Syms.Info si) throws Exception {
        Strategy.Bars b = Strategy.fetch(si, tf, 300);
        Strategy.Result r = new Strategy.Result();
        int n = b.n, i = n - 2;
        r.price = b.c[n - 1];
        r.barTime = b.t[i];
        r.kind = "Donchian";
        double[] a = Strategy.atr(b, 14);
        r.atr = a[i];
        double hi = hh(b, i - 20, i), lo = ll(b, i - 20, i);
        double hiP = hh(b, i - 21, i - 1), loP = ll(b, i - 21, i - 1);
        if (b.c[i] > hi && b.c[i - 1] <= hiP) r.signal = 1;
        else if (b.c[i] < lo && b.c[i - 1] >= loP) r.signal = -1;
        r.slDist = 2 * a[i];
        r.tpDist = 2 * r.slDist;
        return r;
    }

    // ---------- 5. MA 20 / MA 50 cross on H1 (SL beyond the last swing, TP = 2 x SL) ----------
    static Strategy.Result maCross(Syms.Info si) throws Exception {
        Strategy.Bars b = Strategy.fetch(si, tf, 300);
        Strategy.Result r = new Strategy.Result();
        int n = b.n, i = n - 2;               // the crossing candle must be CLOSED
        r.price = b.c[n - 1];
        r.barTime = b.t[i];
        r.kind = "MA 20/50";
        double[] f = Strategy.ema(b.c, 20), s = Strategy.ema(b.c, 50), a = Strategy.atr(b, 14);
        r.atr = a[i];
        r.fast = f[i];
        r.slow = s[i];
        r.trend = f[i] > s[i] ? 1 : -1;
        if (f[i - 1] <= s[i - 1] && f[i] > s[i]) {
            r.signal = 1;
            r.slDist = b.c[i] - ll(b, i - 9, i + 1);     // below the lowest low of the last 10 candles
        } else if (f[i - 1] >= s[i - 1] && f[i] < s[i]) {
            r.signal = -1;
            r.slDist = hh(b, i - 9, i + 1) - b.c[i];     // above the highest high of the last 10 candles
        }
        r.slDist = Math.min(Math.max(r.slDist, 0.5 * a[i]), 3 * a[i]);
        r.tpDist = 2 * r.slDist;
        return r;
    }

    private static double hh(Strategy.Bars b, int from, int to) {
        double v = -1e18;
        for (int k = from; k < to; k++) v = Math.max(v, b.h[k]);
        return v;
    }

    private static double ll(Strategy.Bars b, int from, int to) {
        double v = 1e18;
        for (int k = from; k < to; k++) v = Math.min(v, b.l[k]);
        return v;
    }

    static boolean on(android.content.SharedPreferences p, String id) {
        return p.getBoolean("f_" + id, true);
    }
}
