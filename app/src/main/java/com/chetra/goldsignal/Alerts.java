package com.chetra.goldsignal;

import android.app.Notification;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Build;

import java.util.ArrayList;
import java.util.Locale;

/**
 * Two alerts that are NOT backtested signals, only "look now" notifications:
 *  1. Pin bar (rejection candle) on a CLOSED M15 or H1 candle near EMA20, with the EMA20/50 trend.
 *  2. Price level: the user's own prices; rings once when price crosses the level.
 */
class Alerts {

    static final String[] TFS = {"15m", "1h"};

    // ---------------- 1. pin bar ----------------

    /** +1 bullish pin (long lower wick), -1 bearish pin (long upper wick), 0 none, on candle i. */
    static int pinAt(Strategy.Bars b, double[] e20, double[] e50, double[] atr, int i) {
        double o = b.o[i], h = b.h[i], l = b.l[i], c = b.c[i];
        double range = h - l, body = Math.abs(c - o);
        if (range <= 0 || range < 0.5 * atr[i]) return 0;          // too small to matter
        double upper = h - Math.max(o, c), lower = Math.min(o, c) - l;
        double near = 0.3 * atr[i];
        // bearish: long upper wick, closes in the lower part, touched EMA20 from below, downtrend
        if (upper >= 2 * body && upper >= 0.6 * range && c <= l + 0.4 * range
                && e20[i] < e50[i] && h >= e20[i] - near) return -1;
        // bullish: long lower wick, closes in the upper part, touched EMA20 from above, uptrend
        if (lower >= 2 * body && lower >= 0.6 * range && c >= h - 0.4 * range
                && e20[i] > e50[i] && l <= e20[i] + near) return 1;
        return 0;
    }

    /** Check closed M15 / H1 candles of watched symbols (each symbol about every 2 minutes). */
    static void scanPins(Context c) {
        SharedPreferences p = SignalService.prefs(c);
        if (!p.getBoolean("pin_on", true)) return;
        long now = System.currentTimeMillis();
        int done = 0;
        String shown = p.getString("sym", "XAUUSD");
        for (String sym : Syms.names()) {
            if (done >= 2) return;
            if (!Syms.watched(p, sym) && !sym.equals(shown)) continue;
            if (now - p.getLong("pinMs_" + sym, 0) < 120_000) continue;
            p.edit().putLong("pinMs_" + sym, now).apply();
            done++;
            for (String tf : TFS) {
                try {
                    Strategy.Bars b = Strategy.fetch(Syms.get(sym), tf, "1h".equals(tf) ? 300 : 200);
                    int i = b.n - 2;                                  // last CLOSED candle
                    double[] e20 = Strategy.ema(b.c, 20), e50 = Strategy.ema(b.c, 50), a = Strategy.atr(b, 14);
                    int pin = pinAt(b, e20, e50, a, i);
                    String key = "pinBar_" + sym + tf;
                    if (pin != 0 && b.t[i] != p.getLong(key, 0)
                            && Strategy.marketOpen(sym, now)) {
                        p.edit().putLong(key, b.t[i]).apply();
                        String tfL = "1h".equals(tf) ? "H1" : "M15";
                        String side = pin > 0 ? "BUY" : "SELL";
                        String title = "🕯 " + sym + " " + tfL + ": ទៀនច្រានចោល (pin bar) → មើល " + side;
                        String text = (pin > 0
                                ? "ស្រមោលវែងខាងក្រោម នៅជិត EMA20 ក្នុងនិន្នាការឡើង · តម្លៃត្រូវច្រានឡើងវិញ"
                                : "ស្រមោលវែងខាងលើ នៅជិត EMA20 ក្នុងនិន្នាការធ្លាក់ · តម្លៃត្រូវច្រានចុះវិញ")
                                + "\nការជូនដំណឹងប៉ុណ្ណោះ (មិនទាន់ backtest) · មើលក្រាប់សិន";
                        int id = 2000 + 2 * java.util.Arrays.asList(Syms.names()).indexOf(sym) + ("1h".equals(tf) ? 1 : 0);
                        notify(c, id, sym, title, text);
                        p.edit().putString("pinLast_" + sym, tfL + " " + side + " "
                                + new java.text.SimpleDateFormat("HH:mm", Locale.US).format(new java.util.Date())).apply();
                    }
                } catch (Exception ignored) {
                }
            }
        }
    }

    // ---------------- 2. price levels ----------------

    static ArrayList<Double> levels(SharedPreferences p, String sym) {
        ArrayList<Double> out = new ArrayList<>();
        for (String s : p.getString("lv_" + sym, "").split("[,\\s]+")) {
            try {
                if (!s.isEmpty()) out.add(Double.parseDouble(s));
            } catch (Exception ignored) {
            }
        }
        return out;
    }

    static void saveLevels(SharedPreferences p, String sym, ArrayList<Double> lv) {
        StringBuilder sb = new StringBuilder();
        for (double v : lv) {
            if (sb.length() > 0) sb.append(", ");
            sb.append(Strategy.fmtPrice(sym, v));
        }
        p.edit().putString("lv_" + sym, sb.toString()).remove("lvLast_" + sym).apply();
    }

    /** MT5-level price from our source price (calibration / spot gap), NaN if unknown. */
    static double mt5Price(SharedPreferences p, String sym, double src) {
        if (p.contains("off_" + sym)) return src + p.getFloat("off_" + sym, 0);
        if (p.contains("aoff_" + sym)) return src + p.getFloat("aoff_" + sym, 0);
        if (Syms.get(sym).fx) return src;
        return Double.NaN;
    }

    /** Ring once when the price crosses one of the user's levels; the level is then removed. */
    static void checkLevels(Context c, String sym, double srcPrice) {
        SharedPreferences p = SignalService.prefs(c);
        ArrayList<Double> lv = levels(p, sym);
        if (lv.isEmpty()) return;
        double px = mt5Price(p, sym, srcPrice);
        if (Double.isNaN(px) || px <= 0) return;
        String lk = "lvLast_" + sym;
        if (!p.contains(lk)) {
            p.edit().putFloat(lk, (float) px).apply();
            return;
        }
        double last = p.getFloat(lk, (float) px);
        p.edit().putFloat(lk, (float) px).apply();
        ArrayList<Double> keep = new ArrayList<>();
        double near = "XAUUSD".equals(sym) ? 2.0 : "XAGUSD".equals(sym) ? 0.05 : 2 * Syms.get(sym).pip;
        for (double v : lv) {
            boolean crossed = (last < v && px >= v) || (last > v && px <= v) || Math.abs(px - v) <= near;
            if (crossed) {
                String dir = Math.abs(px - v) <= near && !((last < v && px >= v) || (last > v && px <= v))
                        ? "ជិតដល់" : px >= last ? "ឡើងដល់" : "ធ្លាក់ដល់";
                notify(c, 3000 + java.util.Arrays.asList(Syms.names()).indexOf(sym), sym,
                        "🔔 " + sym + " " + dir + " " + Strategy.fmtPrice(sym, v),
                        "តម្លៃឥឡូវ ≈ " + Strategy.fmtPrice(sym, px) + " · កម្រិតនេះត្រូវបានលុបចេញ", true);
            } else {
                keep.add(v);
            }
        }
        if (keep.size() != lv.size()) {
            StringBuilder sb = new StringBuilder();
            for (double v : keep) {
                if (sb.length() > 0) sb.append(", ");
                sb.append(Strategy.fmtPrice(sym, v));
            }
            p.edit().putString("lv_" + sym, sb.toString()).apply();
        }
    }

    static void notify(Context c, int id, String sym, String title, String text) {
        notify(c, id, sym, title, text, false);
    }

    /** longRing = ring + vibrate about 5 seconds instead of the short beep. */
    static void notify(Context c, int id, String sym, String title, String text, boolean longRing) {
        notify(c, id, sym, title, text, longRing ? 5 : 0);
    }

    /** ringSecs > 0: ring + vibrate that many seconds; 0: the short beep. */
    static void notify(Context c, int id, String sym, String title, String text, int ringSecs) {
        SignalService.createChannels(c);
        if (ringSecs > 0) { SignalService.alarmTitle = title; SignalService.alarmText = text; }
        int fl = Build.VERSION.SDK_INT >= 23 ? PendingIntent.FLAG_IMMUTABLE : 0;
        Intent oi = new Intent(c, OpenMt5Activity.class).putExtra("sym", sym).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        PendingIntent open = PendingIntent.getActivity(c, id, oi, fl | PendingIntent.FLAG_UPDATE_CURRENT);
        Notification.Builder b = Build.VERSION.SDK_INT >= 26
                ? new Notification.Builder(c, SignalService.CH_SIGNAL) : new Notification.Builder(c);
        b.setContentTitle(title).setContentText(text)
                .setStyle(new Notification.BigTextStyle().bigText(text))
                .setSmallIcon(R.drawable.ic_launcher).setContentIntent(open).setAutoCancel(true)
                .setDefaults(Notification.DEFAULT_LIGHTS)
                .setPriority(Notification.PRIORITY_HIGH);
        if (ringSecs > 0) {
            PendingIntent stop = PendingIntent.getBroadcast(c, 9000 + id,
                    new Intent(c, StopAlarmReceiver.class), fl | PendingIntent.FLAG_UPDATE_CURRENT);
            b.addAction(new Notification.Action.Builder(null, "⏹ ឈប់រោទ៍", stop).build());
            b.setDeleteIntent(stop);       // swiping the notification away also stops it
        }
        ((NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE)).notify(id, b.build());
        if (ringSecs > 0) SignalService.alarm(c, ringSecs);
        else SignalService.alert(c);
    }
}
