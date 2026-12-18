package com.chetra.goldsignal;

import java.util.LinkedHashMap;
import java.util.Map;

/** The MT5 symbols the app can watch, their price source and contract size. */
class Syms {

    static class Info {
        final String name;      // MT5 name shown to the user
        final boolean yahoo;    // price source: Yahoo Finance (else Binance)
        final String ticker;    // source ticker
        final String source;    // human readable source
        final double units;     // contract size of 1.00 lot
        final double pip;       // size of one pip
        final int digits;       // price decimals
        final boolean fx;       // show distances in pips (else in $)
        final boolean usdBase;  // USD is the base currency (USDJPY): P/L is in quote ccy
        final boolean crypto;   // trades 24/7
        final boolean delayed;  // source data is ~10 min late
        boolean cross;          // AUD cross (AUDNZD, AUDJPY …): P/L in quote ccy, base is AUD

        Info cross() { cross = true; return this; }

        Info(String name, boolean yahoo, String ticker, String source, double units, double pip,
             int digits, boolean fx, boolean usdBase, boolean crypto, boolean delayed) {
            this.name = name;
            this.yahoo = yahoo;
            this.ticker = ticker;
            this.source = source;
            this.units = units;
            this.pip = pip;
            this.digits = digits;
            this.fx = fx;
            this.usdBase = usdBase;
            this.crypto = crypto;
            this.delayed = delayed;
        }
    }

    static final Map<String, Info> ALL = new LinkedHashMap<>();

    static {
        // same list and order as the STMarket MT5 Quotes screen
        add(new Info("EURUSD", false, "EURUSDT", "EUR/USDT (Binance)", 100000, 0.0001, 5, true, false, false, false));
        add(new Info("GBPUSD", true, "GBPUSD=X", "GBPUSD (Yahoo)", 100000, 0.0001, 5, true, false, false, false));
        add(new Info("USDJPY", true, "JPY=X", "USDJPY (Yahoo)", 100000, 0.01, 3, true, true, false, false));
        add(new Info("USDCHF", true, "CHF=X", "USDCHF (Yahoo)", 100000, 0.0001, 5, true, true, false, false));
        add(new Info("USDCAD", true, "CAD=X", "USDCAD (Yahoo)", 100000, 0.0001, 5, true, true, false, false));
        add(new Info("AUDUSD", true, "AUDUSD=X", "AUDUSD (Yahoo)", 100000, 0.0001, 5, true, false, false, false));
        add(new Info("AUDNZD", true, "AUDNZD=X", "AUDNZD (Yahoo)", 100000, 0.0001, 5, true, false, false, false).cross());
        add(new Info("AUDCAD", true, "AUDCAD=X", "AUDCAD (Yahoo)", 100000, 0.0001, 5, true, false, false, false).cross());
        add(new Info("AUDCHF", true, "AUDCHF=X", "AUDCHF (Yahoo)", 100000, 0.0001, 5, true, false, false, false).cross());
        add(new Info("AUDJPY", true, "AUDJPY=X", "AUDJPY (Yahoo)", 100000, 0.01, 3, true, false, false, false).cross());
        add(new Info("XAUUSD", false, "PAXGUSDT", "PAXG/USDT (Binance)", 100, 0.1, 2, false, false, false, false));
        add(new Info("XAGUSD", true, "SI=F", "Silver futures (Yahoo, យឺត ~10 នាទី)", 5000, 0.01, 3, false, false, false, true));
    }

    /** Last AUDUSD price, used to turn AUD-cross P/L into USD. */
    static volatile double audusd = 0.65;

    private static void add(Info i) { ALL.put(i.name, i); }

    static String valid(String name) { return name != null && ALL.containsKey(name) ? name : "XAUUSD"; }

    static Info get(String name) {
        Info i = name == null ? null : ALL.get(name);
        return i != null ? i : ALL.get("XAUUSD");
    }

    /** Is this symbol watched in the background? (all on by default) */
    static boolean watched(android.content.SharedPreferences p, String sym) {
        return p.getBoolean("watch_" + sym, true);
    }

    static String[] names() { return ALL.keySet().toArray(new String[0]); }

    /** Money for a price move d at 0.01 lot, in USD. */
    static double money(String sym, double d, double lots, double price) {
        Info i = get(sym);
        double m = d * i.units * lots;
        if (i.usdBase && price > 0) return m / price;
        if (i.cross && price > 0) return m / price * audusd;   // quote ccy -> AUD -> USD
        return m;
    }

    static double margin(String sym, double lots, double price, double lev) {
        Info i = get(sym);
        if (lev <= 0) return 0;
        if (i.usdBase) return lots * i.units / lev;
        if (i.cross) return lots * i.units * audusd / lev;     // base is AUD
        return lots * i.units * price / lev;
    }
}
