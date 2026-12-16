package com.chetra.goldsignal;

import org.json.JSONArray;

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
        long barTime;          // open time of the last CLOSED M5 bar
        double price;          // latest price
        int trend;             // 1 up, -1 down, 0 neutral
        double adx, rsi, atr, fast, slow;
        int signal;            // 1 buy, -1 sell, 0 none
        String kind = "";      // "cross" or "pullback"
        double sl, tp, slDist, tpDist;
        boolean marketOpen;
        String sym = "XAUUSD";
    }

    // ---------------- data ----------------
    static Bars fetch(String pair, String interval, int limit) throws Exception {
        URL u = new URL(BASE + pair + "&interval=" + interval + "&limit=" + limit);
        HttpURLConnection con = (HttpURLConnection) u.openConnection();
        con.setConnectTimeout(15000);
        con.setReadTimeout(15000);
        try (InputStream in = con.getInputStream()) {
            ByteArrayOutputStream bo = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int r;
            while ((r = in.read(buf)) > 0) bo.write(buf, 0, r);
            JSONArray a = new JSONArray(bo.toString("UTF-8"));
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
        } finally {
            con.disconnect();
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
    static Result evaluate(String sym, String tfe, String ttf, boolean useTrend) throws Exception {
        String pair = pairFor(sym);
        Bars m5 = fetch(pair, tfe, 300);
        Bars m15 = fetch(pair, ttf, 600);
        if (m5.n < 50 || m15.n < 250) throw new Exception("Not enough price data");

        int n = m5.n;
        int i1 = n - 2;   // last closed bar
        int i2 = n - 3;   // bar before it

        double[] f = ema(m5.c, FAST), s = ema(m5.c, SLOW);
        double[] r = rsi(m5.c, RSI_P), a = atr(m5, ATR_P);

        double[] tf = ema(m15.c, T_FAST), ts = ema(m15.c, T_SLOW), ad = adx(m15, ADX_P);
        int j = m15.n - 2;

        int trend;
        if (ad[j] < MIN_ADX) trend = 0;
        else if (tf[j] > ts[j]) trend = 1;
        else if (tf[j] < ts[j]) trend = -1;
        else trend = 0;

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
        res.marketOpen = goldMarketOpen(System.currentTimeMillis());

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

    // ---------------- timeframes ----------------
    /** Entry timeframes the user can pick, in Binance interval names. */
    static final String[] TFS = {"1m", "5m", "15m"};

    /** Trend filter runs one step higher: M1->M5, M5->M15, M15->H1. */
    static String trendTf(String tf) {
        return "1m".equals(tf) ? "5m" : "15m".equals(tf) ? "1h" : "15m";
    }

    static String label(String tf) {
        switch (tf) {
            case "1m": return "M1";
            case "15m": return "M15";
            case "1h": return "H1";
            default: return "M5";
        }
    }

    static int seconds(String tf) {
        switch (tf) {
            case "1m": return 60;
            case "15m": return 900;
            case "1h": return 3600;
            default: return 300;
        }
    }

    static String nextTf(String tf) {
        for (int i = 0; i < TFS.length; i++) if (TFS[i].equals(tf)) return TFS[(i + 1) % TFS.length];
        return "5m";
    }

    // ---------------- symbols ----------------
    static boolean isFx(String sym) { return "EURUSD".equals(sym); }

    /** Binance pair used as the price source for each MT5 symbol. */
    static String pairFor(String sym) { return isFx(sym) ? "EURUSDT" : "PAXGUSDT"; }

    static String fmtPrice(String sym, double v) {
        return String.format(java.util.Locale.US, isFx(sym) ? "%.5f" : "%.2f", v);
    }

    /** A price distance: pips for EURUSD, dollars for gold. */
    static String dist(String sym, double d) {
        return isFx(sym)
                ? String.format(java.util.Locale.US, "%.1f pips", d / 0.0001)
                : String.format(java.util.Locale.US, "$%.2f", d);
    }

    /** Money moved by that distance at 0.01 lot (EURUSD 1,000 units, gold 1 oz). */
    static double money001(String sym, double d) { return isFx(sym) ? d * 1000 : d; }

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
