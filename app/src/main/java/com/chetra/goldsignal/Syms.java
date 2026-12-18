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
        add(new Info("XAUUSD", false, "PAXGUSDT", "PAXG/USDT (Binance)", 100, 0.1, 2, false, false, false, false));
        add(new Info("EURUSD", false, "EURUSDT", "EUR/USDT (Binance)", 100000, 0.0001, 5, true, false, false, false));
        add(new Info("GBPUSD", true, "GBPUSD=X", "GBPUSD (Yahoo)", 100000, 0.0001, 5, true, false, false, false));
        add(new Info("USDJPY", true, "JPY=X", "USDJPY (Yahoo)", 100000, 0.01, 3, true, true, false, false));
        add(new Info("AUDUSD", true, "AUDUSD=X", "AUDUSD (Yahoo)", 100000, 0.0001, 5, true, false, false, false));
        add(new Info("XAGUSD", true, "SI=F", "Silver futures (Yahoo, យឺត ~10 នាទី)", 5000, 0.01, 3, false, false, false, true));
        add(new Info("USOIL", true, "CL=F", "WTI futures (Yahoo, យឺត ~10 នាទី)", 1000, 0.01, 2, false, false, false, true));
        add(new Info("BTCUSD", false, "BTCUSDT", "BTC/USDT (Binance)", 1, 1, 2, false, false, true, false));
        add(new Info("ETHUSD", false, "ETHUSDT", "ETH/USDT (Binance)", 1, 0.1, 2, false, false, true, false));
    }

    private static void add(Info i) { ALL.put(i.name, i); }

    static Info get(String name) {
        Info i = ALL.get(name);
        return i != null ? i : ALL.get("XAUUSD");
    }

    /** Is this symbol watched in the background? (EURUSD off by default) */
    static boolean watched(android.content.SharedPreferences p, String sym) {
        return p.getBoolean("watch_" + sym, !"EURUSD".equals(sym));
    }

    static String[] names() { return ALL.keySet().toArray(new String[0]); }

    /** Money for a price move d at 0.01 lot, in USD. */
    static double money(String sym, double d, double lots, double price) {
        Info i = get(sym);
        double m = d * i.units * lots;
        return i.usdBase && price > 0 ? m / price : m;
    }

    static double margin(String sym, double lots, double price, double lev) {
        Info i = get(sym);
        if (lev <= 0) return 0;
        return i.usdBase ? lots * i.units / lev : lots * i.units * price / lev;
    }
}
