package com.chetra.goldsignal;

import android.content.SharedPreferences;

import java.util.Locale;

/**
 * Position size table, same maths as the web lot calculator:
 * EURUSD contract 100,000 units, pip 0.0001; XAUUSD contract 100 oz, pip 0.1.
 */
class Lot {
    double balance, riskPct, leverage, riskMoney;
    double lots, loss, profit, margin, pipValue, slPips, tpPips;
    boolean tooSmall, marginHigh, fixed;

    static Lot from(SharedPreferences p, String sym) {
        Lot r = calc(sym, p.getFloat("bal", 3000f), p.getFloat("risk", 1f), p.getFloat("lev", 100f),
                p.getFloat("sld", 0), p.getFloat("tpd", 0), p.getFloat("price", 0));
        if (p.getBoolean("fixed_lot", true)) r.fix(sym, 0.01, p.getFloat("sld", 0), p.getFloat("tpd", 0),
                p.getFloat("price", 0));
        return r;
    }

    /** Always trade a fixed size (default 0.01) for both BUY and SELL. */
    void fix(String sym, double size, double slDist, double tpDist, double price) {
        double pip = Syms.get(sym).pip;
        fixed = true;
        tooSmall = false;
        lots = size;
        loss = Syms.money(sym, slDist, lots, price);
        profit = Syms.money(sym, tpDist, lots, price);
        margin = Syms.margin(sym, lots, price, leverage);
        pipValue = Syms.money(sym, pip, lots, price);
        slPips = slDist / pip;
        tpPips = tpDist / pip;
        marginHigh = margin > balance * 0.5;
    }

    static Lot calc(String sym, double bal, double riskPct, double lev,
                    double slDist, double tpDist, double price) {
        Lot r = new Lot();
        double pip = Syms.get(sym).pip;
        r.balance = bal;
        r.riskPct = riskPct;
        r.leverage = lev;
        r.riskMoney = bal * riskPct / 100.0;
        double lossPerLot = Syms.money(sym, slDist, 1, price);
        double lots = lossPerLot > 0 ? Math.floor(r.riskMoney / lossPerLot * 100 + 1e-9) / 100.0 : 0;
        r.tooSmall = lots < 0.01;
        if (r.tooSmall) lots = 0.01;
        r.lots = lots;
        r.loss = lots * lossPerLot;
        r.profit = Syms.money(sym, tpDist, lots, price);
        r.margin = Syms.margin(sym, lots, price, lev);
        r.pipValue = Syms.money(sym, pip, lots, price);
        r.slPips = slDist / pip;
        r.tpPips = tpDist / pip;
        r.marginHigh = r.margin > bal * 0.5;
        return r;
    }

    String lotText() { return String.format(Locale.US, "%.2f", lots); }

    String note() {
        if (fixed) {
            double pct = balance > 0 ? loss / balance * 100 : 0;
            String s = String.format(Locale.US, "Lot ថេរ 0.01 (BUY និង SELL) · ខាតបើប៉ះ SL $%s = %.1f%% នៃគណនី",
                    money(loss), pct);
            if (marginHigh) s += " · Margin ច្រើនជាងពាក់កណ្តាលគណនី!";
            return s;
        }
        if (tooSmall) return String.format(Locale.US,
                "⚠ សូម្បីតែ 0.01 lot ក៏ខាតលើសពី %s%% ដែរ។ កុំចូល order នេះ ឬទុកលុយច្រើនជាងនេះ។",
                num(riskPct));
        String s = String.format(Locale.US, "ប្រថុយ $%s (%s%%) · ខាតពិតប្រាកដតាម lot ដែលបង្គត់: $%s",
                money(riskMoney), num(riskPct), money(loss));
        if (marginHigh) s += " · Margin ច្រើនជាងពាក់កណ្តាលគណនី!";
        return s;
    }

    boolean warn() { return tooSmall || marginHigh || (fixed && balance > 0 && loss / balance > 0.05); }

    /** label/value pairs for the 2-column table */
    String[][] rows() {
        return new String[][]{
                {"ចម្ងាយ TP", String.format(Locale.US, "%.1f pips", tpPips)},
                {"ចម្ងាយ SL", String.format(Locale.US, "%.1f pips", slPips)},
                {"ខាតបើប៉ះ SL", "-$" + money(loss)},
                {"ចំណេញបើប៉ះ TP", "+$" + money(profit)},
                {"Margin ត្រូវការ", "$" + money(margin)},
                {"Pip value / lot ដែលបានដាក់", "$" + money(pipValue)},
        };
    }

    static String money(double v) { return String.format(Locale.US, "%,.2f", v); }

    static String num(double v) {
        return v == Math.rint(v) ? String.valueOf((long) v) : String.valueOf((float) v);   // 0.4, not 0.4000000059604645
    }
}
