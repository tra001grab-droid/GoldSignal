package com.chetra.goldsignal;

import java.util.Calendar;
import java.util.Locale;
import java.util.TimeZone;

/**
 * XAUUSD v3 Session Breakout, implemented literally from XAUUSD_v3_SessionBreakout_Spec.md
 * (EA XAUUSD_SessionBreakout.mq5 v3.00). Do not add indicators or change numbers.
 *
 * All prices are handled in integer cents so round2 (half away from zero) is exact.
 * All hours are broker SERVER time: GMT+2 in winter, GMT+3 during US daylight saving time.
 */
class SessionBreakout {

    // ---- parameters (spec section 2, do not change) ----
    static final int RANGE_START_HOUR = 1, RANGE_END_HOUR = 9, TRADE_END_HOUR = 15, CLOSE_HOUR = 22;
    static final int DAILY_ATR_PERIOD = 14;
    static final double MIN_RANGE_FRAC = 0.15, MAX_RANGE_FRAC = 0.70;
    static final long BUFFER_C = 30;          // $0.30 in cents
    static final double MAX_SPREAD_USD = 0.50;
    static final int MIN_RANGE_CANDLES = 12;

    /** The six order prices (spec step 4), all in cents. */
    static class Levels {
        long buyE, buySL, buyTP, sellE, sellSL, sellTP, widthC;

        String fmt() {
            return "BUY " + p(buyE) + " / SL " + p(buySL) + " / TP " + p(buyTP)
                    + " · SELL " + p(sellE) + " / SL " + p(sellSL) + " / TP " + p(sellTP);
        }
    }

    static long cents(double v) { return Math.round(v * 100.0); }

    static String p(long c) {
        return String.format(Locale.US, "%s%d.%02d", c < 0 ? "-" : "", Math.abs(c) / 100, Math.abs(c) % 100);
    }

    /** Divide by 2 rounding half away from zero (used for 1.5 x SL). */
    private static long half(long twice) {
        return twice >= 0 ? (twice + 1) / 2 : -((-twice + 1) / 2);
    }

    /** Step 4, exact. */
    static Levels levels(long hiC, long loC) {
        Levels l = new Levels();
        long w = hiC - loC;               // SL_DIST = WIDTH x 1.0
        l.widthC = w;
        l.buyE = hiC + BUFFER_C;
        l.buySL = l.buyE - w;
        l.buyTP = half(2 * l.buyE + 3 * w);     // BUY_ENTRY + 1.5 x SL_DIST
        l.sellE = loC - BUFFER_C;
        l.sellSL = l.sellE + w;
        l.sellTP = half(2 * l.sellE - 3 * w);   // SELL_ENTRY - 1.5 x SL_DIST
        return l;
    }

    /**
     * Steps 2, 3 and 5 at 09:00. Returns a skip reason or null; sets which sides are created.
     * datr = NaN means the ATR is not verified: the 0.15 / 0.70 filter is not applied.
     */
    static String filters(long hiC, long loC, double datr, double spread, long bidC, long askC, boolean[] sides) {
        long w = hiC - loC;
        if (w <= 0) return "range_not_available";
        if (spread > MAX_SPREAD_USD + 1e-9) return "spread_too_wide";
        double wd = w / 100.0;
        if (!Double.isNaN(datr)) {
            if (wd < MIN_RANGE_FRAC * datr) return "range_too_narrow";
            if (wd > MAX_RANGE_FRAC * datr) return "range_too_wide";
        }
        Levels l = levels(hiC, loC);
        sides[0] = l.buyE > askC;
        sides[1] = l.sellE < bidC;
        return null;
    }

    // ---------------- server time ----------------

    /** US daylight saving time: 2nd Sunday of March 07:00 UTC .. 1st Sunday of November 06:00 UTC. */
    static boolean usDst(long utcMs) {
        Calendar c = Calendar.getInstance(TimeZone.getTimeZone("UTC"));
        c.setTimeInMillis(utcMs);
        int y = c.get(Calendar.YEAR);
        long start = nthSunday(y, Calendar.MARCH, 2) + 7 * 3600_000L;
        long end = nthSunday(y, Calendar.NOVEMBER, 1) + 6 * 3600_000L;
        return utcMs >= start && utcMs < end;
    }

    private static long nthSunday(int y, int month, int n) {
        Calendar c = Calendar.getInstance(TimeZone.getTimeZone("UTC"));
        c.clear();
        c.set(y, month, 1, 0, 0, 0);
        while (c.get(Calendar.DAY_OF_WEEK) != Calendar.SUNDAY) c.add(Calendar.DAY_OF_MONTH, 1);
        c.add(Calendar.DAY_OF_MONTH, 7 * (n - 1));
        return c.getTimeInMillis();
    }

    /** UTC ms -> "server clock" ms (UTC+2 winter / UTC+3 summer). */
    static long toServer(long utcMs) { return utcMs + (usDst(utcMs) ? 3 : 2) * 3600_000L; }

    static long serverDayStart(long serverMs) { return Math.floorDiv(serverMs, 86_400_000L) * 86_400_000L; }

    static int serverDow(long serverMs) {
        Calendar c = Calendar.getInstance(TimeZone.getTimeZone("UTC"));
        c.setTimeInMillis(serverMs);
        return c.get(Calendar.DAY_OF_WEEK);
    }

    // ---------------- one day ----------------

    static class Day {
        String date = "", state = "WAITING_RANGE", reason = "";
        long hiC, loC, nowBidC;
        double datr = Double.NaN, spread;
        Levels lv;
        boolean buyOn, sellOn;
        String triggerTime = "", closeTime = "";
        long closeC;
        double resultUsd001;    // P/L at 0.01 lot (approx $1 per $1)
        int candles;
        boolean manual;
        String atrSrc = "";        // "MT5" (typed) or "PAXG"
        boolean atrUnverified;     // manual range without MT5 ATR: filter not applied
        double ratio = Double.NaN; // WIDTH / ATR
        double paxgAtr = Double.NaN;
    }

    /**
     * Run the rules over today's candles.
     *
     * @param m5     M5 candles (UTC open times), bid prices, already shifted to MT5 price level
     * @param h1     H1 candles (UTC) used to build server-day D1 candles for the ATR
     * @param spread assumed ask - bid in USD
     * @param nowUtc current time
     */
    static Day run(Strategy.Bars m5, Strategy.Bars h1, double spread, long nowUtc) {
        return run(m5, h1, spread, nowUtc, null, 0, 0, Double.NaN);
    }

    /** manualDate/manHiC/manLoC: range high/low typed by the user from their own MT5 (overrides data). */
    static Day run(Strategy.Bars m5, Strategy.Bars h1, double spread, long nowUtc,
                   String manualDate, long manHiC, long manLoC, double manAtr) {
        Day d = new Day();
        d.spread = spread;
        long nowS = toServer(nowUtc);
        long day = serverDayStart(nowS);
        d.date = new java.text.SimpleDateFormat("yyyy-MM-dd", Locale.US) {{
            setTimeZone(TimeZone.getTimeZone("UTC"));
        }}.format(new java.util.Date(day));
        long spreadC = Math.round(spread * 100);

        // step 0: weekend
        int dow = serverDow(nowS);
        if (dow == Calendar.SATURDAY || dow == Calendar.SUNDAY) {
            d.state = "SKIPPED";
            d.reason = "weekend";
            return d;
        }
        long rs = day + RANGE_START_HOUR * 3600_000L, re = day + RANGE_END_HOUR * 3600_000L;
        long te = day + TRADE_END_HOUR * 3600_000L, ce = day + CLOSE_HOUR * 3600_000L;

        // step 1: range = candles opening 01:00 .. 08:55 server
        long hi = Long.MIN_VALUE, lo = Long.MAX_VALUE;
        int cnt = 0, last = -1;
        for (int i = 0; i < m5.n - 1; i++) {               // last element is still forming
            long ts = toServer(m5.t[i]);
            if (ts >= rs && ts <= re - 300_000L) {
                hi = Math.max(hi, cents(m5.h[i]));
                lo = Math.min(lo, cents(m5.l[i]));
                cnt++;
                last = i;
            }
        }
        boolean manual = manualDate != null && manualDate.equals(d.date) && manHiC > manLoC;
        if (manual) {
            hi = manHiC;
            lo = manLoC;
            d.manual = true;
        }
        d.candles = cnt;
        if (cnt > 0 || manual) {
            d.hiC = hi;
            d.loC = lo;
        }
        d.nowBidC = cents(m5.c[m5.n - 1]);
        if (nowS < re) {
            d.state = "WAITING_RANGE";
            d.paxgAtr = dailyAtr(h1, day);      // shown as an estimate while waiting
            return d;
        }
        if (cnt < MIN_RANGE_CANDLES && !manual) {
            d.state = "SKIPPED";
            d.reason = "range_not_available";
            return d;
        }

        // step 3 data: ATR(14) SMA of D1 TR, last COMPLETED server day
        // ATR(14) on D1 = SMA of the last 14 TRs, last COMPLETED server day (shift 1).
        d.paxgAtr = dailyAtr(h1, day);
        boolean manAtrOk = manual && !Double.isNaN(manAtr) && manAtr > 0;
        double atrForFilter;
        if (manAtrOk) {                       // MT5 ATR typed by the user
            d.datr = manAtr;
            d.atrSrc = "MT5";
            atrForFilter = manAtr;
        } else if (manual) {                  // MT5 range but no MT5 ATR: never skip on a PAXG ATR
            d.datr = d.paxgAtr;
            d.atrSrc = "PAXG";
            d.atrUnverified = true;
            atrForFilter = Double.NaN;
        } else {
            d.datr = d.paxgAtr;
            d.atrSrc = "PAXG";
            atrForFilter = d.paxgAtr;
            if (Double.isNaN(d.datr)) {
                d.state = "SKIPPED";
                d.reason = "atr_not_available";
                return d;
            }
        }
        if (!Double.isNaN(d.datr) && d.datr > 0) d.ratio = (hi - lo) / 100.0 / d.datr;

        // bid / ask at 09:00 = close of the 08:55 candle
        if (last < 0) {
            for (int i = 0; i < m5.n - 1; i++) if (toServer(m5.t[i]) < re) last = i;
        }
        long bidC = cents(m5.c[last]), askC = bidC + spreadC;
        boolean[] sides = new boolean[2];
        String skip = filters(hi, lo, atrForFilter, spread, bidC, askC, sides);
        if (skip != null) {
            d.state = "SKIPPED";
            d.reason = skip;
            return d;
        }
        d.lv = levels(hi, lo);
        d.buyOn = sides[0];
        d.sellOn = sides[1];
        d.state = "PENDING";
        if (!d.buyOn && !d.sellOn) {
            d.state = "EXPIRED";
            return d;
        }

        // steps 6-8 on the candles after 09:00
        int side = 0;
        java.text.SimpleDateFormat hm = new java.text.SimpleDateFormat("HH:mm", Locale.US);
        hm.setTimeZone(TimeZone.getTimeZone("UTC"));
        for (int i = last + 1; i < m5.n; i++) {
            long ts = toServer(m5.t[i]);
            long h = cents(m5.h[i]), l = cents(m5.l[i]), c = cents(m5.c[i]);
            if (side == 0) {
                if (ts >= te) break;
                boolean b = d.buyOn && h + spreadC >= d.lv.buyE;      // ask >= BUY_ENTRY
                boolean s = d.sellOn && l <= d.lv.sellE;              // bid <= SELL_ENTRY
                if (b && s) {   // both in one candle: whichever level is nearer the candle open
                    long o = cents(m5.o[i]);
                    if (Math.abs(d.lv.buyE - o) <= Math.abs(o - d.lv.sellE)) s = false;
                    else b = false;
                }
                if (b || s) {
                    side = b ? 1 : -1;
                    d.state = b ? "ACTIVE_BUY" : "ACTIVE_SELL";
                    d.triggerTime = hm.format(new java.util.Date(ts));
                    continue;   // exits are checked from the next candle
                }
            } else {
                if (ts >= ce) {
                    closeTime(d, side, cents(m5.o[i]), spreadC, "CLOSED_TIME", hm, ce);
                    return d;
                }
                if (side > 0) {
                    boolean sl = l <= d.lv.buySL, tp = h >= d.lv.buyTP;   // bid
                    if (sl || tp) {
                        finish(d, side, sl ? "CLOSED_SL" : "CLOSED_TP", sl ? d.lv.buySL : d.lv.buyTP, hm, ts);
                        return d;
                    }
                } else {
                    boolean sl = h + spreadC >= d.lv.sellSL, tp = l + spreadC <= d.lv.sellTP;   // ask
                    if (sl || tp) {
                        finish(d, side, sl ? "CLOSED_SL" : "CLOSED_TP", sl ? d.lv.sellSL : d.lv.sellTP, hm, ts);
                        return d;
                    }
                }
            }
        }
        if (side == 0 && nowS >= te) d.state = "EXPIRED";
        if (side != 0 && nowS >= ce) closeTime(d, side, d.nowBidC, spreadC, "CLOSED_TIME", hm, ce);
        return d;
    }

    private static void closeTime(Day d, int side, long bidC, long spreadC, String st,
                                  java.text.SimpleDateFormat hm, long ce) {
        long px = side > 0 ? bidC : bidC + spreadC;     // BUY at bid, SELL at ask
        finish(d, side, st, px, hm, ce);
    }

    private static void finish(Day d, int side, String st, long exitC,
                               java.text.SimpleDateFormat hm, long ts) {
        d.state = st;
        d.closeC = exitC;
        d.closeTime = hm.format(new java.util.Date(ts));
        long entry = side > 0 ? d.lv.buyE : d.lv.sellE;
        d.resultUsd001 = (side > 0 ? exitC - entry : entry - exitC) / 100.0;
    }

    /** ATR(14) = SMA of the last 14 daily TRs, days = server days Mon-Fri, excluding today. */
    static double dailyAtr(Strategy.Bars h1, long todayServer) {
        java.util.ArrayList<double[]> days = new java.util.ArrayList<>();   // {high, low, close}
        long cur = Long.MIN_VALUE;
        double[] dd = null;
        for (int i = 0; i < h1.n; i++) {
            long ts = toServer(h1.t[i]);
            long ds = serverDayStart(ts);
            if (ds >= todayServer) break;
            int dow = serverDow(ts);
            if (dow == Calendar.SATURDAY || dow == Calendar.SUNDAY) continue;
            if (ds != cur) {
                cur = ds;
                dd = new double[]{h1.h[i], h1.l[i], h1.c[i]};
                days.add(dd);
            } else {
                dd[0] = Math.max(dd[0], h1.h[i]);
                dd[1] = Math.min(dd[1], h1.l[i]);
                dd[2] = h1.c[i];
            }
        }
        int n = days.size();
        if (n < DAILY_ATR_PERIOD + 1) return Double.NaN;
        double sum = 0;
        for (int k = n - DAILY_ATR_PERIOD; k < n; k++) {
            double[] a = days.get(k), pv = days.get(k - 1);
            sum += Math.max(a[0] - a[1], Math.max(Math.abs(a[0] - pv[2]), Math.abs(a[1] - pv[2])));
        }
        return sum / DAILY_ATR_PERIOD;
    }

    /** States worked out from PAXG prices, not from the broker: never shown as fact. */
    static boolean approx(String st) {
        return st.startsWith("ACTIVE") || st.startsWith("CLOSED") || "EXPIRED".equals(st);
    }

    /** Khmer text for each state / skip reason. */
    static String stateKh(String st) {
        switch (st) {
            case "WAITING_RANGE": return "កំពុងវាស់ range (01:00–09:00 server)";
            case "SKIPPED": return "រំលងថ្ងៃនេះ";
            case "PENDING": return "ដាក់ BUY STOP + SELL STOP · រង់ចាំបំបែក";
            case "ACTIVE_BUY": return "ប្រហែល BUY បានចូល · ពិនិត្យ MT5 ហើយលុប SELL STOP";
            case "ACTIVE_SELL": return "ប្រហែល SELL បានចូល · ពិនិត្យ MT5 ហើយលុប BUY STOP";
            case "CLOSED_TP": return "បិទនៅ TP ✅";
            case "CLOSED_SL": return "បិទនៅ SL ❌";
            case "CLOSED_TIME": return "បិទម៉ោង 22:00 server";
            case "EXPIRED": return "គ្មានអ្វីបំបែកមុន 15:00 · លុប order រង់ចាំចោល";
            default: return st;
        }
    }

    static String reasonKh(String r) {
        switch (r) {
            case "weekend": return "ចុងសប្តាហ៍";
            case "range_not_available": return "គ្មានទិន្នន័យ range";
            case "spread_too_wide": return "spread ធំជាង $0.50";
            case "range_too_narrow": return "range តូចពេក (< 0.15 × ATR ថ្ងៃ)";
            case "range_too_wide": return "range ធំពេក (> 0.70 × ATR ថ្ងៃ)";
            case "atr_not_available": return "គ្មានទិន្នន័យ ATR ថ្ងៃ";
            default: return r;
        }
    }

    /** Section 7 self-test. Returns lines with ✔ / ✘. */
    static String selfTest() {
        StringBuilder sb = new StringBuilder();
        Levels l = levels(369002, 361913);
        String got = l.fmt();
        String want = "BUY 3690.32 / SL 3619.43 / TP 3796.66 · SELL 3618.83 / SL 3689.72 / TP 3512.50";
        sb.append(got.equals(want) ? "✔ " : "✘ ").append("2026-12-21: ").append(got).append('\n');
        long bid = 365000, ask = 365020;
        Object[][] cases = {
                {365500L, 365200L, "range_too_narrow"},
                {368000L, 364000L, "range_too_wide"},
                {366000L, 364000L, "BUY 3660.30 / SL 3640.30 / TP 3690.30 · SELL 3639.70 / SL 3659.70 / TP 3609.70"},
                {364900L, 363000L, "SELL only"},
        };
        for (Object[] cs : cases) {
            long h = (Long) cs[0], lo = (Long) cs[1];
            boolean[] sd = new boolean[2];
            String r = filters(h, lo, 40.00, 0.20, bid, ask, sd);
            String res;
            if (r != null) res = r;
            else if (sd[0] && sd[1]) res = levels(h, lo).fmt();
            else res = sd[1] ? "SELL only" : sd[0] ? "BUY only" : "none";
            sb.append(res.equals(cs[2]) ? "✔ " : "✘ ").append(p(h)).append('/').append(p(lo)).append(": ").append(res).append('\n');
        }
        return sb.toString().trim();
    }
}
