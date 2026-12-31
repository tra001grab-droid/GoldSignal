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
    static final String[] NAMES = {"1 London Breakout", "2 Trend H1", "3 Supertrend H1", "4 Donchian H1", "5 MA 20/50 M15"};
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
        return now - lastMs >= ("1h".equals(tfOf(id)) ? 5 * 60_000 : 60_000);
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

    /** Fixed timeframes (backtest 28/12): 5 MA = M15, 3 Supertrend = H1; 2 and 4 follow the picker. */
    static String tfOf(String id) {
        return "f5".equals(id) ? "15m" : "f3".equals(id) ? "1h" : "f1".equals(id) ? londonTf() : tf;
    }

    /** TP of formula 5 as a multiple of its SL (1, 1.5 or 2), chosen in the app. */
    static volatile double f5tp = 2.0;

    static long life(String id) { return tfMs(tfOf(id)); }

    /** Trend filter: H1 EMA20/50 and H4 EMA50/200 (last closed bars) must both point the signal's way. */
    static boolean trendOk(String sym, int side) throws Exception {
        Syms.Info si = Syms.get(sym);
        Strategy.Bars h1 = Strategy.fetch(si, "1h", 300);
        Strategy.Bars h4 = Strategy.fetch(si, "4h", 400);
        int i = h1.n - 2, j = h4.n - 2;
        double[] a = Strategy.ema(h1.c, 20), b = Strategy.ema(h1.c, 50);
        double[] c = Strategy.ema(h4.c, 50), d = Strategy.ema(h4.c, 200);
        int t1 = a[i] > b[i] ? 1 : -1, t4 = c[j] > d[j] ? 1 : -1;
        return t1 == side && t4 == side;
    }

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
        Strategy.Bars b = Strategy.fetch(si, "1h", 300);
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
        Strategy.Bars b = Strategy.fetch(si, "15m", 300);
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
        r.tpDist = f5tp * r.slDist;
        return r;
    }

    // ---------- 📷 instant analysis: 5 votes, right now ----------
    /** Result.signal = overall side (needs 3 of 5 votes), Result.kind = the votes as text. */
    static Strategy.Result analyze(String sym) throws Exception {
        Syms.Info si = Syms.get(sym);
        Strategy.Bars m5 = Strategy.fetch(si, "5m", 300);
        Strategy.Bars m15 = Strategy.fetch(si, "15m", 600);
        Strategy.Bars h1 = Strategy.fetch(si, "1h", 300);
        Strategy.Bars h4 = Strategy.fetch(si, "4h", 400);
        Strategy.Result r = new Strategy.Result();
        r.sym = sym;
        r.price = m5.c[m5.n - 1];
        int[] v = new int[5];
        // 1. M15 trend: EMA50 vs EMA200 with ADX >= 16
        int j = m15.n - 2;
        double[] tf = Strategy.ema(m15.c, 50), ts = Strategy.ema(m15.c, 200), ad = Strategy.adx(m15, 14);
        v[0] = ad[j] < 16 ? 0 : tf[j] > ts[j] ? 1 : tf[j] < ts[j] ? -1 : 0;
        // 2. H1 EMA20 vs EMA50
        int i = h1.n - 2;
        double[] e20 = Strategy.ema(h1.c, 20), e50 = Strategy.ema(h1.c, 50);
        v[1] = e20[i] > e50[i] ? 1 : e20[i] < e50[i] ? -1 : 0;
        // 3. H1 Supertrend direction
        v[2] = stDir(h1)[i];
        // 4. H4 trend
        int k = h4.n - 2;
        double[] f4 = Strategy.ema(h4.c, 50), s4 = Strategy.ema(h4.c, 200);
        v[3] = f4[k] > s4[k] && h4.c[k] > f4[k] ? 1 : f4[k] < s4[k] && h4.c[k] < f4[k] ? -1 : 0;
        // 5. RSI M5 momentum
        double rs = Strategy.rsi(m5.c, 14)[m5.n - 2];
        v[4] = rs > 55 ? 1 : rs < 45 ? -1 : 0;
        int sum = 0;
        for (int x : v) sum += x;
        r.signal = sum >= 3 ? 1 : sum <= -3 ? -1 : 0;
        // right now: last closed M15 candle vs its EMA20, plus RSI M5. The trend votes are slow;
        // during a pullback against the trend, say "wait" instead of BUY/SELL.
        double[] m20 = Strategy.ema(m15.c, 20);
        int now = m15.c[j] > m20[j] && rs >= 50 ? 1 : m15.c[j] < m20[j] && rs <= 50 ? -1 : 0;
        if (r.signal > 0 && now < 0) {
            r.signal = 0;
            r.note = "និន្នាការឡើង ↑ · តែឥឡូវកំពុងធ្លាក់ ↓ · រង់ចាំ កុំ BUY ពេលនេះ";
        } else if (r.signal < 0 && now > 0) {
            r.signal = 0;
            r.note = "និន្នាការចុះ ↓ · តែឥឡូវកំពុងឡើង ↑ · រង់ចាំ កុំ SELL ពេលនេះ";
        } else if (r.signal != 0 && now == 0) {
            r.signal = 0;
            r.note = (sum > 0 ? "និន្នាការឡើង ↑" : "និន្នាការចុះ ↓") + " · ឥឡូវមិនច្បាស់ · រង់ចាំ";
        }
        // overstretched: don't chase a move that has already run too far
        if (r.signal < 0 && rs < 30) {
            r.signal = 0;
            r.note = String.format(java.util.Locale.US, "⚠ ធ្លាក់ខ្លាំងពេកហើយ (RSI %.0f) រង់ចាំលោតឡើងសិន", rs);
        } else if (r.signal > 0 && rs > 70) {
            r.signal = 0;
            r.note = String.format(java.util.Locale.US, "⚠ ឡើងខ្លាំងពេកហើយ (RSI %.0f) រង់ចាំធ្លាក់ចុះសិន", rs);
        }
        r.trend = sum;
        r.rsi = rs;
        double a = Strategy.atr(h1, 14)[i];
        r.atr = a;
        r.slDist = 1.5 * a;
        r.tpDist = 2 * r.slDist;
        String[] nm = {"M15", "H1", "ST", "H4", "RSI"};
        StringBuilder sb = new StringBuilder();
        for (int q = 0; q < 5; q++) sb.append(q > 0 ? " " : "").append(nm[q]).append(v[q] > 0 ? "↑" : v[q] < 0 ? "↓" : "–");
        sb.append(String.format(java.util.Locale.US, " %.0f", rs));   // RSI value, e.g. "RSI↓ 38"
        sb.append(" · ឥឡូវ").append(now > 0 ? "↑" : now < 0 ? "↓" : "–");
        r.kind = sb.toString();
        return r;
    }

    static int[] stDir(Strategy.Bars b) {
        int n = b.n;
        double[] a = Strategy.atr(b, 10);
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
        }
        return dir;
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
        // after the 28/12 backtest only 3 and 5 are on by default
        if ("f1".equals(id) || "f2".equals(id) || "f4".equals(id)) return false;   // removed (29/12)
        return p.getBoolean("f_" + id, true);
    }
}
