package com.chetra.goldsignal;

import java.util.Locale;

/**
 * Classic (floor) pivot points from yesterday's H, L, C. A statistic, NOT a buy/sell signal.
 * Full precision inside; round to 2 decimals only when displaying.
 */
class Pivots {
    double p, r1, s1, r2, s2;

    static Pivots compute(double h, double l, double c) {
        Pivots v = new Pivots();
        v.p = (h + l + c) / 3.0;
        v.r1 = 2 * v.p - l;
        v.s1 = 2 * v.p - h;
        v.r2 = v.p + (h - l);
        v.s2 = v.p - (h - l);
        return v;
    }

    static String f(double x) { return String.format(Locale.US, "%.2f", x); }

    /** Where the price sits among the levels, neutral wording (Khmer / English). */
    String position(double price) {
        if (price > r2) return "តម្លៃនៅលើ R2 / Price is above R2";
        if (price > r1) return "តម្លៃនៅចន្លោះ R1 និង R2 / Price is between R1 and R2";
        if (price > p) return "តម្លៃនៅចន្លោះ P និង R1 / Price is between P and R1";
        if (price > s1) return "តម្លៃនៅចន្លោះ S1 និង P / Price is between S1 and P";
        if (price > s2) return "តម្លៃនៅចន្លោះ S2 និង S1 / Price is between S2 and S1";
        return "តម្លៃនៅក្រោម S2 / Price is below S2";
    }

    /** Spec test: MT5 day 2026-12-23, H 3622.53, L 3568.17, C 3619.81. */
    static String selfTest() {
        Pivots v = compute(3622.53, 3568.17, 3619.81);
        String got = "R2 " + f(v.r2) + " · R1 " + f(v.r1) + " · P " + f(v.p) + " · S1 " + f(v.s1) + " · S2 " + f(v.s2);
        String want = "R2 3657.86 · R1 3638.84 · P 3603.50 · S1 3584.48 · S2 3549.14";
        return (got.equals(want) ? "✔ " : "✘ ") + got;
    }
}
