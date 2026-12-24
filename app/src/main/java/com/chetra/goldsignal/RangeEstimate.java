package com.chetra.goldsignal;

import java.util.Calendar;

/**
 * "Daily range estimate (ATR)": a statistic, NOT a prediction and NOT a buy/sell signal.
 * No direction, no arrows, no up/down colours.
 */
class RangeEstimate {

    long normalLo, normalHi, strongLo, strongHi;   // whole dollars
    long usedPct = -1;                             // % of ATR already used today, -1 = unknown
    long roomLeft = -1;                            // typical $ left, -1 = unknown
    boolean movedMore;                             // used > 100 %

    static RangeEstimate compute(double price, double atr, double todayHigh, double todayLow) {
        RangeEstimate r = new RangeEstimate();
        r.normalLo = Math.round(price - 0.5 * atr);
        r.normalHi = Math.round(price + 0.5 * atr);
        r.strongLo = Math.round(price - 1.0 * atr);
        r.strongHi = Math.round(price + 1.0 * atr);
        if (todayHigh > 0 && todayLow > 0 && todayHigh >= todayLow && atr > 0) {
            double used = todayHigh - todayLow;
            r.usedPct = Math.round(used / atr * 100.0);
            r.roomLeft = Math.round(Math.max(0, atr - used));
            r.movedMore = used > atr;
        }
        return r;
    }

    /** Dec 24, Dec 25, Dec 31, Jan 1. */
    static boolean holiday(long ms) {
        Calendar c = Calendar.getInstance();
        c.setTimeInMillis(ms);
        int m = c.get(Calendar.MONTH), d = c.get(Calendar.DAY_OF_MONTH);
        return (m == Calendar.DECEMBER && (d == 24 || d == 25 || d == 31)) || (m == Calendar.JANUARY && d == 1);
    }

    /** Spec test: PRICE 3612, ATR 100, HIGH 3630, LOW 3585. */
    static String selfTest() {
        RangeEstimate r = compute(3612, 100, 3630, 3585);
        String got = "Normal day " + r.normalLo + " – " + r.normalHi
                + " · Strong day " + r.strongLo + " – " + r.strongHi
                + " · Range used today " + r.usedPct + "% · Typical room left $" + r.roomLeft;
        String want = "Normal day 3562 – 3662 · Strong day 3512 – 3712 · Range used today 45% · Typical room left $55";
        return (got.equals(want) ? "✔ " : "✘ ") + got;
    }
}
