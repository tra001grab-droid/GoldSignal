package com.chetra.goldsignal;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.ServiceInfo;
import android.os.Build;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.IBinder;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

public class SignalService extends Service {

    public static final String ACTION_STOP = "com.chetra.goldsignal.STOP";
    public static final String ACTION_OVERLAY_SHOW = "com.chetra.goldsignal.OVERLAY_SHOW";
    public static final String ACTION_OVERLAY_HIDE = "com.chetra.goldsignal.OVERLAY_HIDE";
    static final String CH_RUN = "running";
    static final String CH_SIGNAL = "signals_quiet";   // the app plays its own alarm; channel stays silent
    static final int ID_RUN = 1;
    static final long INTERVAL_MS = 10_000;

    private HandlerThread thread;
    private Handler handler;
    private Overlay overlay;
    private android.os.PowerManager.WakeLock wake;
    /** true only while the service really runs (prefs can be stale after an update / kill). */
    static volatile boolean alive = false;

    /** Start monitoring if the user had it on (after update, reboot or app open). */
    static void ensureRunning(Context c) {
        if (alive || !prefs(c).getBoolean("want_run", false) || !License.ok(c)) return;
        try {
            Intent i = new Intent(c, SignalService.class);
            if (Build.VERSION.SDK_INT >= 26) c.startForegroundService(i);
            else c.startService(i);
        } catch (Exception ignored) {
        }
    }

    private final Runnable loop = new Runnable() {
        @Override
        public void run() {
            if (!License.check(SignalService.this, false)) {   // code paused / moved / offline > 1 day
                prefs(SignalService.this).edit().putBoolean("want_run", false).apply();
                stopSelf();
                return;
            }
            check(SignalService.this);
            scanAll(SignalService.this);
            scanFormulas(SignalService.this);
            sessionBreakout(SignalService.this);
            Alerts.scanPins(SignalService.this);
            handler.postDelayed(this,
                    Syms.get(prefs(SignalService.this).getString("sym", "XAUUSD")).yahoo ? 20_000 : INTERVAL_MS);
        }
    };

    @Override
    public IBinder onBind(Intent intent) { return null; }

    @Override
    public void onCreate() {
        super.onCreate();
        createChannels(this);
        startAsForeground();
        alive = true;
        SharedPreferences sp0 = prefs(this);
        Syms.audusd = sp0.getFloat("px_AUDUSD", 0.65f);
        sp0.edit().putString("sym", Syms.valid(sp0.getString("sym", "XAUUSD"))).apply();
        prefs(this).edit().putBoolean("running", true).putBoolean("want_run", true).apply();
        try {
            android.os.PowerManager pm = (android.os.PowerManager) getSystemService(POWER_SERVICE);
            wake = pm.newWakeLock(android.os.PowerManager.PARTIAL_WAKE_LOCK, "GoldSignal:check");
            wake.setReferenceCounted(false);
            wake.acquire();
        } catch (Exception ignored) {
        }
        thread = new HandlerThread("gold-signal");
        thread.start();
        handler = new Handler(thread.getLooper());
        handler.post(loop);
        overlay = new Overlay(this);
        if (prefs(this).getBoolean("ov_on", true)) overlay.show();
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent != null && ACTION_STOP.equals(intent.getAction())) {
            prefs(this).edit().putBoolean("want_run", false).apply();
            stopSelf();
            return START_NOT_STICKY;
        }
        if (intent != null && ACTION_OVERLAY_SHOW.equals(intent.getAction())) {
            prefs(this).edit().putBoolean("ov_on", true).apply();
            overlay.show();
        }
        if (intent != null && ACTION_OVERLAY_HIDE.equals(intent.getAction())) {
            prefs(this).edit().putBoolean("ov_on", false).apply();
            overlay.hide();
        }
        return START_STICKY;
    }

    @Override
    public void onDestroy() {
        alive = false;
        prefs(this).edit().putBoolean("running", false).apply();
        try { if (wake != null && wake.isHeld()) wake.release(); } catch (Exception ignored) {}
        if (overlay != null) overlay.hide();
        if (handler != null) handler.removeCallbacksAndMessages(null);
        if (thread != null) thread.quitSafely();
        super.onDestroy();
    }

    /** Switch the watched symbol and check it right away. */
    static void setSym(Context c, String s) {
        prefs(c).edit().putString("sym", s).putString("checked", "").apply();
        new Thread(() -> check(c)).start();
    }

    static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences("state", MODE_PRIVATE);
    }

    static void createChannels(Context c) {
        if (Build.VERSION.SDK_INT < 26) return;
        NotificationManager nm = (NotificationManager) c.getSystemService(NOTIFICATION_SERVICE);
        nm.createNotificationChannel(new NotificationChannel(
                CH_RUN, "កំពុងតាមដាន", NotificationManager.IMPORTANCE_LOW));
        NotificationChannel sig = new NotificationChannel(CH_SIGNAL, "សញ្ញា Buy/Sell", NotificationManager.IMPORTANCE_HIGH);
        sig.setSound(null, null);          // no phone notification sound: Volume key stops the app's alarm fully
        sig.enableVibration(false);
        nm.createNotificationChannel(sig);
        try { nm.deleteNotificationChannel("signals"); } catch (Exception ignored) { }
    }

    private void startAsForeground() {
        Notification.Builder b = Build.VERSION.SDK_INT >= 26
                ? new Notification.Builder(this, CH_RUN)
                : new Notification.Builder(this);
        int fl = Build.VERSION.SDK_INT >= 23 ? PendingIntent.FLAG_IMMUTABLE : 0;
        PendingIntent open = PendingIntent.getActivity(this, 0,
                new Intent(this, MainActivity.class), fl);
        Notification n = b.setContentTitle("Gold Signal កំពុងតាមដាន")
                .setContentText("ពិនិត្យរៀងរាល់ 10 វិនាទី · M5")
                .setSmallIcon(R.drawable.ic_launcher)
                .setContentIntent(open)
                .setOngoing(true)
                .build();
        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(ID_RUN, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE);
        } else {
            startForeground(ID_RUN, n);
        }
    }

    /** V3 M5 filters (backtest 29/12): XAUUSD only · H1 & H4 trend agree · 07:00–16:00 UTC
     *  (14:00–23:00 Cambodia) · TP = 2 × SL. A signal that fails any of them becomes "no signal". */
    static Strategy.Result v3Filter(Strategy.Result r) {
        if (r == null || r.signal == 0) return r;
        int h = java.util.Calendar.getInstance(java.util.TimeZone.getTimeZone("UTC")).get(java.util.Calendar.HOUR_OF_DAY);
        boolean ok = "XAUUSD".equals(r.sym) && h >= 7 && h < 16;
        if (ok) {
            try { ok = Formulas.trendOk(r.sym, r.signal); } catch (Exception e) { ok = false; }
        }
        if (!ok) {
            r.signal = 0;
            return r;
        }
        r.tpDist = 2 * r.slDist;
        r.tp = r.signal > 0 ? r.price + r.tpDist : r.price - r.tpDist;
        return r;
    }

    /** Runs the strategy once, stores the result, and notifies on a new signal. */
    static Strategy.Result check(Context c) {
        SharedPreferences p = prefs(c);
        String now = new SimpleDateFormat("HH:mm:ss", Locale.US).format(new Date());
        String sym = p.getString("sym", "XAUUSD");
        try {
            Strategy.Result r = v3Filter(Strategy.evaluate(sym, true));
            String blocked = process(c, r);
            Alerts.checkLevels(c, sym, r.price);
            // gold / silver: learn the gap between our data and the real spot price (once a minute)
            if (("XAUUSD".equals(sym) || "XAGUSD".equals(sym))
                    && System.currentTimeMillis() - p.getLong("spotMs_" + sym, 0) > 60_000) {
                try {
                    double spot = Strategy.fetchSpot(sym.substring(0, 3));
                    if (spot > 0 && r.price > 0 && Math.abs(spot - r.price) < r.price * 0.03)
                        p.edit().putFloat("aoff_" + sym, (float) (spot - r.price))
                                .putLong("spotMs_" + sym, System.currentTimeMillis()).apply();
                } catch (Exception ignored) {
                }
            }
            if (!p.getBoolean("f_v3", true)) r.signal = 0;   // V3 M5 (restored v6.9)
            String showKind = r.signal != 0 ? "V3 M5" : "—";
            if (r.signal == 0 && Formulas.supports(sym)) {
                long nowF = System.currentTimeMillis();
                for (int fi = 0; fi < Formulas.IDS.length; fi++) {
                    String k = sym + "_" + Formulas.IDS[fi];
                    if (!Formulas.on(p, Formulas.IDS[fi])) continue;
                    int fs = p.getInt("fsig_" + k, 0);
                    if (fs != 0 && p.getLong("fexp_" + k, 0) > nowF) {
                        r.signal = fs;
                        r.slDist = p.getFloat("fsld_" + k, 0);
                        r.tpDist = p.getFloat("ftpd_" + k, 0);
                        showKind = Formulas.NAMES[fi];
                        blocked = "";
                        break;
                    }
                }
            }
            p.edit().putString("showKind", showKind).apply();
            p.edit()
                    .putString("blocked", blocked)
                    .putString("checked", now)
                    .putString("rsym", sym)
                    .putString("error", "")
                    .putFloat("price", (float) r.price)
                    .putInt("trend", r.trend)
                    .putFloat("adx", (float) r.adx)
                    .putFloat("rsi", (float) r.rsi)
                    .putFloat("atr", (float) r.atr)
                    .putFloat("fast", (float) r.fast)
                    .putFloat("slow", (float) r.slow)
                    .putBoolean("open", r.marketOpen)
                    .putInt("signal", r.signal)
                    .putFloat("sl", (float) r.sl)
                    .putFloat("tp", (float) r.tp)
                    .putFloat("sld", (float) r.slDist)
                    .putFloat("tpd", (float) r.tpDist)
                    .putString("scan_" + sym, scanText(r))
                    .apply();
            return r;
        } catch (Exception e) {
            p.edit().putString("checked", now)
                    .putString("error", "មិនអាចទាញតម្លៃបាន: " + e.getClass().getSimpleName())
                    .apply();
            return null;
        }
    }

    private static String scanText(Strategy.Result r) {
        String t = new SimpleDateFormat("HH:mm", Locale.US).format(new Date());
        return t + " " + (r.signal > 0 ? "BUY" : r.signal < 0 ? "SELL" : "—");
    }

    /** Formulas 1-4 on XAUUSD / EURUSD, each checked about once a minute. */
    static void scanFormulas(Context c) {
        SharedPreferences p = prefs(c);
        Formulas.tf = p.getString("ftf", "1h");
        Formulas.f5tp = 2.0;   // TP fixed at 1:2
        if (!p.getBoolean("mig_v60", false))      // one time: keep only formulas 3 and 5
            p.edit().putBoolean("f_f1", false).putBoolean("f_f2", false).putBoolean("f_f4", false)
                    .putBoolean("f_f3", true).putBoolean("f_f5", true).putBoolean("mig_v60", true).apply();
        long nowMs = System.currentTimeMillis();
        int done = 0;
        for (String sym : Formulas.SYMS) {
            if (!Syms.watched(p, sym) && !sym.equals(p.getString("sym", ""))) continue;
            for (String id : Formulas.IDS) {
                if (done >= 4) return;
                if (!Formulas.on(p, id)) continue;
                String k = sym + "_" + id;
                if (!Formulas.due(id, p.getLong("fmMs_" + k, 0), nowMs)) continue;
                p.edit().putLong("fmMs_" + k, nowMs).apply();
                done++;
                try {
                    Strategy.Result r = Formulas.evaluate(sym, id);
                    // ring only when H1 and H4 trends agree with the signal; otherwise it is not a signal
                    if (r.signal != 0 && !Formulas.trendOk(sym, r.signal)) {
                        p.edit().putString("fblk_" + k, new SimpleDateFormat("HH:mm", Locale.US).format(new Date())
                                + " " + (r.signal > 0 ? "BUY" : "SELL") + " ✗ H1/H4").apply();
                        r.signal = 0;
                    }
                    int sig = r.signal;
                    process(c, r);
                    long close = r.barTime + Formulas.life(id);
                    p.edit().putInt("fsig_" + k, sig)
                            .putFloat("fsld_" + k, (float) r.slDist)
                            .putFloat("ftpd_" + k, (float) r.tpDist)
                            .putLong("fexp_" + k, close + Formulas.life(id))
                            .putString("fscan_" + k, scanText(r))
                            .apply();
                } catch (Exception e) {
                    p.edit().putString("fscan_" + k,
                            new SimpleDateFormat("HH:mm", Locale.US).format(new Date()) + " ✗").apply();
                }
            }
        }
    }

    /** Formula 6: XAUUSD v3 Session Breakout (spec v3.00), updated once a minute. */
    static void sessionBreakout(Context c) {
        SharedPreferences p = prefs(c);
        boolean sbOn = p.getBoolean("f_sb", true);
        resetStaleManual(p);
        long now = System.currentTimeMillis();
        if (now - p.getLong("sb_ms", 0) < 60_000) return;
        p.edit().putLong("sb_ms", now).apply();
        try {
            Syms.Info si = Syms.get("XAUUSD");
            Strategy.Bars m5 = Strategy.fetch(si, "5m", 400);
            Strategy.Bars h1 = Strategy.fetch(si, "1h", 600);
            // PAXG -> MT5 gold price level: user calibration, else live spot gap
            String src;
            double off;
            if (p.contains("off_XAUUSD")) { off = p.getFloat("off_XAUUSD", 0); src = "កែតម្រូវដោយដៃ"; }
            else if (p.contains("aoff_XAUUSD")) { off = p.getFloat("aoff_XAUUSD", 0); src = "តម្លៃ spot"; }
            else {
                try {
                    off = Strategy.fetchSpot("XAU") - m5.c[m5.n - 1];
                    p.edit().putFloat("aoff_XAUUSD", (float) off).apply();
                    src = "តម្លៃ spot";
                } catch (Exception e) { off = 0; src = "PAXG (មិនទាន់កែតម្រូវ)"; }
            }
            Strategy.Bars s5 = new Strategy.Bars();
            s5.n = m5.n; s5.t = m5.t;
            s5.o = new double[m5.n]; s5.h = new double[m5.n]; s5.l = new double[m5.n]; s5.c = new double[m5.n];
            for (int i = 0; i < m5.n; i++) {
                s5.o[i] = m5.o[i] + off; s5.h[i] = m5.h[i] + off; s5.l[i] = m5.l[i] + off; s5.c[i] = m5.c[i] + off;
            }
            // data for the "Daily range estimate (ATR)" card: today's (server day) high / low, price, PAXG ATR
            long today = SessionBreakout.serverDayStart(SessionBreakout.toServer(now));
            double dHi = -1, dLo = -1;
            for (int i = 0; i < s5.n; i++) {
                if (SessionBreakout.serverDayStart(SessionBreakout.toServer(s5.t[i])) != today) continue;
                dHi = dHi < 0 ? s5.h[i] : Math.max(dHi, s5.h[i]);
                dLo = dLo < 0 ? s5.l[i] : Math.min(dLo, s5.l[i]);
            }
            hiLoAlarm(c, p, s5.c[s5.n - 1], dHi, dLo, sdf0(today));
            try { maMidAlarm(c, p, si, off, s5.c[s5.n - 1]); } catch (Exception ignored) { }
            double pAtr = SessionBreakout.dailyAtr(h1, today);
            // pivots (feed): last COMPLETED server day that has a gold candle (no weekends, Dec 25, Jan 1)
            double[] yd = lastDay(h1, today);
            if (yd != null)
                p.edit().putFloat("pv_h", (float) (yd[0] + off)).putFloat("pv_l", (float) (yd[1] + off))
                        .putFloat("pv_c", (float) (yd[2] + off)).apply();
            java.text.SimpleDateFormat sdf = new java.text.SimpleDateFormat("yyyy-MM-dd", Locale.US);
            sdf.setTimeZone(java.util.TimeZone.getTimeZone("UTC"));
            p.edit().putFloat("re_px", (float) s5.c[s5.n - 1]).putString("re_src", src)
                    .putFloat("re_hi", (float) dHi).putFloat("re_lo", (float) dLo)
                    .putFloat("re_patr", (float) (Double.isNaN(pAtr) ? -1 : pAtr))
                    .putString("re_day", sdf.format(new java.util.Date(today)))
                    .putLong("data_ok_ms", now).putString("data_err", "").apply();
            if (!sbOn) return;
            SessionBreakout.Day d = SessionBreakout.run(s5, h1, p.getFloat("sb_spread", 0.40f), now,
                    p.getString("sb_mdate", null), p.getLong("sb_mhi", 0), p.getLong("sb_mlo", 0),
                    p.contains("sb_matr") && serverDay(now).equals(p.getString("sb_matr_day", ""))
                            ? p.getFloat("sb_matr", 0) : Double.NaN);
            SharedPreferences.Editor ed = p.edit()
                    .putString("sb_date", d.date).putString("sb_state", d.state).putString("sb_reason", d.reason)
                    .putLong("sb_hi", d.hiC).putLong("sb_lo", d.loC).putInt("sb_cnt", d.candles)
                    .putFloat("sb_datr", (float) (Double.isNaN(d.datr) ? -1 : d.datr))
                    .putBoolean("sb_buyOn", d.buyOn).putBoolean("sb_sellOn", d.sellOn)
                    .putString("sb_trig", d.triggerTime).putString("sb_closeT", d.closeTime)
                    .putFloat("sb_result", (float) d.resultUsd001)
                    .putString("sb_src", d.manual ? "Range ពី MT5 (វាយដោយដៃ)" : "PAXG + " + src)
                    .putString("sb_err", "")
                    .putString("sb_atrsrc", d.atrSrc).putBoolean("sb_atrunv", d.atrUnverified)
                    .putFloat("sb_ratio", (float) (Double.isNaN(d.ratio) ? -1 : d.ratio))
                    .putFloat("sb_paxgatr", (float) (Double.isNaN(d.paxgAtr) ? -1 : d.paxgAtr));
            if (d.lv != null) {
                ed.putLong("sb_bE", d.lv.buyE).putLong("sb_bSL", d.lv.buySL).putLong("sb_bTP", d.lv.buyTP)
                        .putLong("sb_sE", d.lv.sellE).putLong("sb_sSL", d.lv.sellSL).putLong("sb_sTP", d.lv.sellTP);
            }
            ed.apply();
            String key = d.date + d.state;
            if (!key.equals(p.getString("sb_notified", "")) && !"WAITING_RANGE".equals(d.state)) {
                p.edit().putString("sb_notified", key).apply();
                if (!"SKIPPED".equals(d.state) || !"weekend".equals(d.reason)) notifySB(c, d);
            }
        } catch (Exception e) {
            p.edit().putString("sb_err", e.getClass().getSimpleName())
                    .putString("data_err", e.getClass().getSimpleName()).putLong("data_err_ms", now).apply();
        }
    }

    /** Current broker-server day "yyyy-MM-dd". */
    static String serverDay(long nowUtc) {
        java.text.SimpleDateFormat f = new java.text.SimpleDateFormat("yyyy-MM-dd", Locale.US);
        f.setTimeZone(java.util.TimeZone.getTimeZone("UTC"));
        return f.format(new java.util.Date(SessionBreakout.serverDayStart(SessionBreakout.toServer(nowUtc))));
    }

    /** {high, low, close} of the last completed server day with a gold candle, or null. */
    static double[] lastDay(Strategy.Bars h1, long todayServer) {
        double[] cur = null;
        double[] lastFull = null;
        long curDay = Long.MIN_VALUE;
        for (int i = 0; i < h1.n; i++) {
            long ts = SessionBreakout.toServer(h1.t[i]);
            long ds = SessionBreakout.serverDayStart(ts);
            if (ds >= todayServer) break;
            java.util.Calendar c = java.util.Calendar.getInstance(java.util.TimeZone.getTimeZone("UTC"));
            c.setTimeInMillis(ts);
            int dow = c.get(java.util.Calendar.DAY_OF_WEEK), m = c.get(java.util.Calendar.MONTH),
                    dd = c.get(java.util.Calendar.DAY_OF_MONTH);
            if (dow == java.util.Calendar.SATURDAY || dow == java.util.Calendar.SUNDAY) continue;
            if ((m == java.util.Calendar.DECEMBER && dd == 25) || (m == java.util.Calendar.JANUARY && dd == 1)) continue;
            if (ds != curDay) {
                curDay = ds;
                cur = new double[]{h1.h[i], h1.l[i], h1.c[i]};
                lastFull = cur;
            } else {
                cur[0] = Math.max(cur[0], h1.h[i]);
                cur[1] = Math.min(cur[1], h1.l[i]);
                cur[2] = h1.c[i];
            }
        }
        return lastFull;
    }

    /** Drop the manual MT5 ATR (and range) once a new server day starts. */
    static void resetStaleManual(SharedPreferences p) {
        String today = serverDay(System.currentTimeMillis());
        if (p.contains("sb_matr") && !today.equals(p.getString("sb_matr_day", ""))) {
            p.edit().remove("sb_matr").remove("sb_matr_day").apply();
        }
        if (!today.equals(p.getString("pv_mday", today))) {
            p.edit().remove("pv_mh").remove("pv_ml").remove("pv_mc").remove("pv_mday").apply();
        }
        if (p.contains("sb_mdate") && !today.equals(p.getString("sb_mdate", ""))) {
            p.edit().remove("sb_mdate").remove("sb_mhi").remove("sb_mlo").apply();
        }
    }

    /**
     * ONE ATR source for every card: the MT5 ATR the user typed TODAY, else the PAXG ATR.
     * Returns {value} and puts the label in label[0]: "MT5" or "PAXG approximate". value <= 0 = unknown.
     */
    static double sharedAtr(SharedPreferences p, String[] label) {
        resetStaleManual(p);
        if (p.contains("sb_matr") && serverDay(System.currentTimeMillis()).equals(p.getString("sb_matr_day", ""))) {
            label[0] = "MT5";
            return p.getFloat("sb_matr", 0);
        }
        label[0] = "PAXG approximate";
        float a = p.getFloat("re_patr", -1);
        return a > 0 ? a : p.getFloat("sb_paxgatr", -1);
    }

    static String sbOrders(SharedPreferences p) {
        StringBuilder sb = new StringBuilder();
        if (p.getBoolean("sb_buyOn", false))
            sb.append("BUY STOP ").append(SessionBreakout.p(p.getLong("sb_bE", 0)))
                    .append(" · SL ").append(SessionBreakout.p(p.getLong("sb_bSL", 0)))
                    .append(" · TP ").append(SessionBreakout.p(p.getLong("sb_bTP", 0)));
        if (p.getBoolean("sb_sellOn", false)) {
            if (sb.length() > 0) sb.append("\n");
            sb.append("SELL STOP ").append(SessionBreakout.p(p.getLong("sb_sE", 0)))
                    .append(" · SL ").append(SessionBreakout.p(p.getLong("sb_sSL", 0)))
                    .append(" · TP ").append(SessionBreakout.p(p.getLong("sb_sTP", 0)));
        }
        return sb.toString();
    }

    private static void notifySB(Context c, SessionBreakout.Day d) {
        createChannels(c);
        SharedPreferences p = prefs(c);
        String title = "XAUUSD 6 Session v3 · " + SessionBreakout.stateKh(d.state)
                + (SessionBreakout.approx(d.state) ? " (approximate)" : "");
        if ("PENDING".equals(d.state) && d.atrUnverified) title += " · ATR unverified";
        String text;
        switch (d.state) {
            case "PENDING": text = "ដាក់ order រង់ចាំក្នុង MT5 (Lot 0.01):\n" + sbOrders(p)
                    + "\nលុបចោលបើមិនទាន់ចូលមុន 15:00 server"; break;
            case "ACTIVE_BUY": text = "ប្រហែល BUY បានចូលនៅ " + d.triggerTime + " server (approximate, PAXG) · "
                    + "ពិនិត្យក្នុង MT5 · បើ BUY STOP ចូលពិត ត្រូវលុប SELL STOP ចោល"; break;
            case "ACTIVE_SELL": text = "ប្រហែល SELL បានចូលនៅ " + d.triggerTime + " server (approximate, PAXG) · "
                    + "ពិនិត្យក្នុង MT5 · បើ SELL STOP ចូលពិត ត្រូវលុប BUY STOP ចោល"; break;
            case "SKIPPED": text = "មូលហេតុ: " + SessionBreakout.reasonKh(d.reason); break;
            case "EXPIRED": text = "15:00 server: លុប BUY STOP / SELL STOP ដែលនៅសល់ក្នុង MT5 (approximate, PAXG)"; break;
            case "CLOSED_TIME": text = "បិទ trade ដែលនៅបើកភ្លាម (22:00 server) · ប្រហែល "
                    + String.format(Locale.US, "%+.2f", d.resultUsd001) + " $ នៅ 0.01 lot"; break;
            default: text = String.format(Locale.US, "approximate (PAXG): លទ្ធផលប្រហែល %+.2f $ នៅ 0.01 lot · ពិនិត្យ History ក្នុង MT5", d.resultUsd001);
        }
        int fl = Build.VERSION.SDK_INT >= 23 ? PendingIntent.FLAG_IMMUTABLE : 0;
        Intent oi = new Intent(c, OpenMt5Activity.class).putExtra("sym", "XAUUSD").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        PendingIntent open = PendingIntent.getActivity(c, 990, oi, fl | PendingIntent.FLAG_UPDATE_CURRENT);
        Notification.Builder b = Build.VERSION.SDK_INT >= 26 ? new Notification.Builder(c, CH_SIGNAL) : new Notification.Builder(c);
        Notification n = b.setContentTitle(title).setContentText(text)
                .setStyle(new Notification.BigTextStyle().bigText(text))
                .setSmallIcon(R.drawable.ic_launcher).setContentIntent(open).setAutoCancel(true)
                .setDefaults(Notification.DEFAULT_LIGHTS)
                .setPriority(Notification.PRIORITY_HIGH).build();
        ((NotificationManager) c.getSystemService(NOTIFICATION_SERVICE)).notify(990, n);
        if (d.state.equals("PENDING") || d.state.startsWith("ACTIVE") || d.state.equals("CLOSED_TIME")) alert(c);
    }

    /** "1 London BUY · 2 Trend — ..." for the shown symbol, or "" if formulas don't apply. */
    static String formulaLine(SharedPreferences p, String sym) {
        if (!Formulas.supports(sym)) return "";
        long now = System.currentTimeMillis();
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < Formulas.IDS.length; i++) {
            String id = Formulas.IDS[i];
            if (!Formulas.on(p, id)) continue;
            String k = sym + "_" + id;
            int sg = p.getLong("fexp_" + k, 0) > now ? p.getInt("fsig_" + k, 0) : 0;
            if (sb.length() > 0) sb.append(" · ");
            sb.append(i + 1).append(" ").append(sg > 0 ? "BUY" : sg < 0 ? "SELL" : "—");
        }
        // 6 Session Breakout v3 (XAUUSD only)
        if ("XAUUSD".equals(sym) && p.getBoolean("f_sb", true)) {
            String st = p.getString("sb_state", "");
            String t;
            switch (st) {
                case "PENDING": t = "STOP"; break;          // both pending orders placed
                case "ACTIVE_BUY": t = "BUY≈"; break;       // approximate (PAXG)
                case "ACTIVE_SELL": t = "SELL≈"; break;
                case "WAITING_RANGE": t = "⏳"; break;
                default: t = "—";
            }
            if (sb.length() > 0) sb.append(" · ");
            sb.append("6 ").append(t);
        }
        return sb.toString();
    }

    /** Watch every enabled symbol in the background (each one about once a minute). */
    static void scanAll(Context c) {
        SharedPreferences p = prefs(c);
        String shown = p.getString("sym", "XAUUSD");
        long nowMs = System.currentTimeMillis();
        int done = 0;
        for (String sym : Syms.names()) {
            if (done >= 3) break;   // keep each loop short
            if (sym.equals(shown) || !Syms.watched(p, sym)) continue;
            if (nowMs - p.getLong("scanMs_" + sym, 0) < 60_000) continue;
            p.edit().putLong("scanMs_" + sym, nowMs).apply();
            done++;
            try {
                Strategy.Result r = v3Filter(Strategy.evaluate(sym, true));
                process(c, r);
                Alerts.checkLevels(c, sym, r.price);
                p.edit().putString("scan_" + sym, scanText(r)).apply();
            } catch (Exception e) {
                p.edit().putString("scan_" + sym,
                        new SimpleDateFormat("HH:mm", Locale.US).format(new Date()) + " ✗").apply();
            }
        }
    }

    /** 30-min opposite-signal block, then notify once per bar per symbol. Returns the block reason. */
    static synchronized String process(Context c, Strategy.Result r) {
        SharedPreferences p = prefs(c);
        if ("AUDUSD".equals(r.sym) && r.price > 0) {
            Syms.audusd = r.price;
            p.edit().putFloat("px_AUDUSD", (float) r.price).apply();
        }
        String sym = r.sym;
        String key = r.formula == null ? sym : sym + "_" + r.formula;
        long nowMs = System.currentTimeMillis();
        String blocked = "";
        int lastSide = p.getInt("lastSide_" + sym, 0);
        long lastMs = p.getLong("lastSigMs_" + sym, 0);
        // V3 can be switched off for XAUUSD / EURUSD
        if (r.formula == null && !p.getBoolean("f_v3", true)) return blocked;   // V3 M5 off
        if (r.formula == null && r.signal != 0 && r.signal == -lastSide && nowMs - lastMs < 30 * 60_000L) {
            long mins = (nowMs - lastMs) / 60_000L;
            blocked = String.format(Locale.US, "បិទសញ្ញា %s ព្រោះ %s ទើបចេញ %d នាទីមុន (ទីផ្សាររេ)",
                    r.signal > 0 ? "BUY" : "SELL", lastSide > 0 ? "BUY" : "SELL", mins);
            r.signal = 0;
        }
        if (r.signal != 0 && r.marketOpen && r.barTime != p.getLong("lastBar_" + key, 0)) {
            SharedPreferences.Editor ed0 = p.edit().putLong("lastBar_" + key, r.barTime)
                    .putLong("sigMs_" + key, nowMs);   // alert time, shown in the overlay symbol list
            if (r.formula == null) ed0.putInt("lastSide_" + sym, r.signal);
            ed0.apply();
            if (r.formula == null) p.edit().putLong("lastSigMs_" + sym, nowMs).apply();
            String side = r.signal > 0 ? "BUY" : "SELL";
            // 📷 check: if the 5-vote analysis points the OTHER way, stay silent (no sound, vibration or notification)
            // only a STRONG opposite vote (-4/5 or -5/5) silences it; -3/5 still rings
            int ana = 0, votes = 0;
            try { Strategy.Result ar = Formulas.analyze(sym); ana = ar.signal; votes = ar.trend; } catch (Exception ignored) { }
            boolean disagree = votes * r.signal <= -4;
            String line = String.format(Locale.US,
                    "%s  %s %s (%s)  SL -%s  TP +%s",
                    new SimpleDateFormat("dd/MM HH:mm", Locale.US).format(new Date()),
                    sym, side, r.formula == null ? "V3 " + r.kind : "រូបមន្ត " + Formulas.SHORT[Formulas.index(r.formula)],
                    Strategy.dist(sym, r.slDist), Strategy.dist(sym, r.tpDist));
            String hist = p.getString("history", "");
            String[] old = hist.isEmpty() ? new String[0] : hist.split("\n");
            if (disagree) line += "  🔕 📷 " + (votes > 0 ? "BUY" : "SELL") + " " + (votes > 0 ? "+" : "") + votes + "/5 មិនស្រប · មិនរោទ៍";
            StringBuilder sb = new StringBuilder(line);
            for (int i = 0; i < Math.min(old.length, 29); i++) sb.append("\n").append(old[i]);
            p.edit().putString("history", sb.toString()).apply();
            if (!disagree) {
                notifySignal(c, side, r);
                alert(c);
                if (p.getBoolean("jump_mt5", true)) {     // bring MT5 to the front over any app, window on this symbol
                    try {
                        c.getApplicationContext().startActivity(new Intent(c, OpenMt5Activity.class)
                                .putExtra("sym", r.sym).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                    } catch (Exception ignored) { }
                }
            }
        }
        return blocked;
    }

    /** Vibrate 3 times as an ALARM, so it still buzzes when the phone is on silent / vibrate-off. */
    /** Vibrate + "beep beep" 3 times on the ALARM channel, in the background. */
    private static String sdf0(long day) {
        java.text.SimpleDateFormat f = new java.text.SimpleDateFormat("yyyy-MM-dd", Locale.US);
        f.setTimeZone(java.util.TimeZone.getTimeZone("UTC"));
        return f.format(new java.util.Date(day));
    }

    /** XAUUSD near today's High / Low (server day): ring 5 s once; re-arm after price moves $5 away. */
    static final double HL_NEAR = 2.0, HL_AWAY = 5.0;

    static void hiLoAlarm(Context c, SharedPreferences p, double px, double hi, double lo, String day) {
        if (!p.getBoolean("hl_on", true) || hi <= 0 || lo <= 0 || hi - lo < 10
                || !Strategy.marketOpen("XAUUSD", System.currentTimeMillis())) return;
        if (!day.equals(p.getString("hl_day", ""))) {
            p.edit().putString("hl_day", day).putBoolean("hl_armH", true).putBoolean("hl_armL", true).apply();
        }
        SharedPreferences.Editor ed = p.edit();
        String hit = null;
        if (hi - px <= HL_NEAR) {
            if (p.getBoolean("hl_armH", true)) { hit = String.format(Locale.US, "ជិត High ថ្ងៃនេះ %.2f", hi); ed.putBoolean("hl_armH", false); }
        } else if (hi - px >= HL_AWAY) ed.putBoolean("hl_armH", true);
        if (px - lo <= HL_NEAR) {
            if (p.getBoolean("hl_armL", true)) { hit = String.format(Locale.US, "ជិត Low ថ្ងៃនេះ %.2f", lo); ed.putBoolean("hl_armL", false); }
        } else if (px - lo >= HL_AWAY) ed.putBoolean("hl_armL", true);
        ed.apply();
        if (hit == null) return;
        Alerts.notify(c, 2990, "XAUUSD", "XAUUSD " + hit,
                String.format(Locale.US, "តម្លៃ ≈%.2f (approximate) · High/Low ពី app អាចខុស MT5 ~$2", px), 15);
    }

    /** XAUUSD touches the middle of EMA20 and EMA50 on M15 (current bar, like the MT5 lines): ring 5 s once;
     *  re-arm after price moves $4 away from the middle. Skipped when the two lines are closer than $1. */
    static void maMidAlarm(Context c, SharedPreferences p, Syms.Info si, double off, double px) throws Exception {
        if (!p.getBoolean("mm_on", true) || !Strategy.marketOpen("XAUUSD", System.currentTimeMillis())) return;
        Strategy.Bars b = Strategy.fetch(si, "15m", 300);
        double[] cl = new double[b.n];
        for (int i = 0; i < b.n; i++) cl[i] = b.c[i] + off;
        double e20 = Strategy.ema(cl, 20)[b.n - 1], e50 = Strategy.ema(cl, 50)[b.n - 1];
        double mid = (e20 + e50) / 2;
        p.edit().putFloat("mm_mid", (float) mid).putFloat("mm_e20", (float) e20).putFloat("mm_e50", (float) e50).apply();
        if (Math.abs(e20 - e50) < 1.0) return;
        double hi = b.h[b.n - 1] + off, lo = b.l[b.n - 1] + off;     // the forming M15 candle
        boolean touch = Math.abs(px - mid) <= 1.0 || (lo <= mid && hi >= mid && Math.abs(px - mid) <= 2.0);
        if (touch && p.getBoolean("mm_arm", true)) {
            p.edit().putBoolean("mm_arm", false).apply();
            Alerts.notify(c, 2991, "XAUUSD", String.format(Locale.US, "XAUUSD ប៉ះកណ្តាល MA20 / MA50 (M15) ≈%.2f", mid),
                    String.format(Locale.US, "EMA20 %.2f · EMA50 %.2f · តម្លៃ ≈%.2f (approximate)", e20, e50, px), 15);
        } else if (Math.abs(px - mid) >= 4.0) {
            p.edit().putBoolean("mm_arm", true).apply();
        }
    }

    /** Ring + vibrate for about 5 seconds on the alarm channel. */
    static void alarm5s(Context c) { alarm(c, 5); }

    /** Ring + vibrate for about `secs` seconds on the alarm channel. */
    static volatile boolean alarmStop, alarmRunning;
    static volatile String alarmTitle = "", alarmText = "";

    /** Ring + vibrate for about `secs` seconds on the alarm channel. Volume Up / Down stops it. */
    static void alarm(Context c, int secs) {
        SharedPreferences p = prefs(c);
        boolean vib = p.getBoolean("vib_on", true), snd = p.getBoolean("sound_on", true);
        int vol = p.getInt("vol", 80);
        Context app = c.getApplicationContext();
        if (alarmRunning) return;          // one alarm at a time
        alarmRunning = true;
        alarmStop = false;
        try {   // full-screen stop page: turns the screen on, catches Volume Up / Down even when the screen was off
            app.startActivity(new Intent(app, AlarmActivity.class)
                    .putExtra("title", alarmTitle).putExtra("text", alarmText)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_NO_USER_ACTION));
        } catch (Exception ignored) { }
        new Thread(() -> {
            android.os.Vibrator v = null;
            android.media.AudioManager am = (android.media.AudioManager) app.getSystemService(Context.AUDIO_SERVICE);
            int st = android.media.AudioManager.STREAM_ALARM, old = -1;
            android.media.ToneGenerator tg = null;
            android.database.ContentObserver obs = null;
            android.content.BroadcastReceiver rcv = null;
            Handler main = new Handler(android.os.Looper.getMainLooper());
            try {
                if (snd && vol > 0) {
                    int mx = am.getStreamMaxVolume(st);
                    int want = Math.min(mx - 1, Math.max(1, Math.round(mx * vol / 100f)));   // below max: Volume Up still registers
                    if (am.getStreamVolume(st) != want) { old = am.getStreamVolume(st); am.setStreamVolume(st, want, 0); }
                }
                Thread.sleep(300);
                // any volume change (Volume Up or Down) while ringing stops it — two ways to hear it
                final int[] ss = {android.media.AudioManager.STREAM_ALARM, android.media.AudioManager.STREAM_MUSIC,
                        android.media.AudioManager.STREAM_RING, android.media.AudioManager.STREAM_NOTIFICATION};
                final int[] v0 = new int[ss.length];
                for (int k = 0; k < ss.length; k++) v0[k] = am.getStreamVolume(ss[k]);
                obs = new android.database.ContentObserver(main) {
                    @Override public void onChange(boolean self) {
                        for (int k = 0; k < ss.length; k++) if (am.getStreamVolume(ss[k]) != v0[k]) alarmStop = true;
                    }
                };
                app.getContentResolver().registerContentObserver(android.provider.Settings.System.CONTENT_URI, true, obs);
                rcv = new android.content.BroadcastReceiver() {
                    @Override public void onReceive(Context x, Intent i) { alarmStop = true; }
                };
                android.content.IntentFilter fl = new android.content.IntentFilter("android.media.VOLUME_CHANGED_ACTION");
                if (Build.VERSION.SDK_INT >= 33) app.registerReceiver(rcv, fl, Context.RECEIVER_EXPORTED);
                else app.registerReceiver(rcv, fl);
                if (vib) {
                    long[] pat = new long[2 * secs];
                    for (int k = 0; k < secs; k++) { pat[2 * k] = k == 0 ? 0 : 300; pat[2 * k + 1] = 700; }
                    v = Build.VERSION.SDK_INT >= 31
                            ? ((android.os.VibratorManager) app.getSystemService(Context.VIBRATOR_MANAGER_SERVICE)).getDefaultVibrator()
                            : (android.os.Vibrator) app.getSystemService(Context.VIBRATOR_SERVICE);
                    if (v != null && v.hasVibrator()) {
                        if (Build.VERSION.SDK_INT >= 33)
                            v.vibrate(android.os.VibrationEffect.createWaveform(pat, -1),
                                    android.os.VibrationAttributes.createForUsage(android.os.VibrationAttributes.USAGE_ALARM));
                        else if (Build.VERSION.SDK_INT >= 26)
                            v.vibrate(android.os.VibrationEffect.createWaveform(pat, -1),
                                    new android.media.AudioAttributes.Builder().setUsage(android.media.AudioAttributes.USAGE_ALARM).build());
                        else v.vibrate(pat, -1);
                    }
                }
                if (snd && vol > 0) tg = new android.media.ToneGenerator(st, 100);
                long end = System.currentTimeMillis() + secs * 1000L;
                while (System.currentTimeMillis() < end && !alarmStop) {
                    if (tg != null) tg.startTone(android.media.ToneGenerator.TONE_CDMA_ALERT_CALL_GUARD, 400);
                    for (int k = 0; k < 5 && !alarmStop; k++) Thread.sleep(100);
                }
            } catch (Exception ignored) {
            } finally {
                if (tg != null) { try { tg.stopTone(); } catch (Exception ignored) { } tg.release(); }
                if (v != null) try { v.cancel(); } catch (Exception ignored) { }
                if (rcv != null) try { app.unregisterReceiver(rcv); } catch (Exception ignored) { }
                if (obs != null) try { app.getContentResolver().unregisterContentObserver(obs); } catch (Exception ignored) { }
                alarmRunning = false;
                if (old >= 0) try { am.setStreamVolume(st, old, 0); } catch (Exception ignored) { }
            }
        }).start();
    }

    static void alert(Context c) {
        SharedPreferences p = prefs(c);
        boolean vib = p.getBoolean("vib_on", true), snd = p.getBoolean("sound_on", true);
        int vol = p.getInt("vol", 80);
        new Thread(() -> {
            if (vib) buzz3(c);
            if (snd && vol > 0) beeps(c, vol);
        }).start();
    }

    /** Beep-beep x3 on the alarm stream; raises alarm volume briefly if it is low/muted, then restores it. */
    static void beeps(Context c, int volPct) {
        android.media.AudioManager am = (android.media.AudioManager) c.getSystemService(Context.AUDIO_SERVICE);
        int st = android.media.AudioManager.STREAM_ALARM;
        int old = -1;
        android.media.ToneGenerator tg = null;
        try {
            int max = am.getStreamMaxVolume(st);
            int cur = am.getStreamVolume(st);
            int want = Math.max(1, Math.round(max * volPct / 100f));
            if (cur != want) {
                old = cur;
                am.setStreamVolume(st, want, 0);
            }
            tg = new android.media.ToneGenerator(st, 100);
            tg.startTone(android.media.ToneGenerator.TONE_PROP_BEEP, 160);
            Thread.sleep(260);
            tg.startTone(android.media.ToneGenerator.TONE_PROP_BEEP, 160);
            Thread.sleep(300);
            Thread.sleep(200);
        } catch (Exception ignored) {
        } finally {
            if (tg != null) tg.release();
            if (old >= 0) {
                try { am.setStreamVolume(st, old, 0); } catch (Exception ignored) {}
            }
        }
    }

    static void buzz3(Context c) {
        try {
            long[] pat = {0, 450, 250, 450, 250, 450};
            android.os.Vibrator v;
            if (Build.VERSION.SDK_INT >= 31) {
                v = ((android.os.VibratorManager) c.getSystemService(Context.VIBRATOR_MANAGER_SERVICE))
                        .getDefaultVibrator();
            } else {
                v = (android.os.Vibrator) c.getSystemService(Context.VIBRATOR_SERVICE);
            }
            if (v == null || !v.hasVibrator()) return;
            if (Build.VERSION.SDK_INT >= 33) {
                v.vibrate(android.os.VibrationEffect.createWaveform(pat, -1),
                        android.os.VibrationAttributes.createForUsage(
                                android.os.VibrationAttributes.USAGE_ALARM));
            } else if (Build.VERSION.SDK_INT >= 26) {
                v.vibrate(android.os.VibrationEffect.createWaveform(pat, -1),
                        new android.media.AudioAttributes.Builder()
                                .setUsage(android.media.AudioAttributes.USAGE_ALARM).build());
            } else {
                v.vibrate(pat, -1);
            }
        } catch (Exception ignored) {
        }
    }

    static void notifySignal(Context c, String side, Strategy.Result r) {
        createChannels(c);
        Notification.Builder b = Build.VERSION.SDK_INT >= 26
                ? new Notification.Builder(c, CH_SIGNAL)
                : new Notification.Builder(c);
        int fl = Build.VERSION.SDK_INT >= 23 ? PendingIntent.FLAG_IMMUTABLE : 0;
        int nid = 1000 + 10 * java.util.Arrays.asList(Syms.names()).indexOf(r.sym)
                + (r.formula == null ? 0 : 1 + Formulas.index(r.formula));
        Intent oi = new Intent(c, OpenMt5Activity.class).putExtra("sym", r.sym)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        PendingIntent open = PendingIntent.getActivity(c, nid, oi, fl | PendingIntent.FLAG_UPDATE_CURRENT);
        String text = String.format(Locale.US,
                "SL ចម្ងាយ %s · TP ចម្ងាយ %s ពីតម្លៃចូលក្នុង MT5",
                Strategy.dist(r.sym, r.slDist), Strategy.dist(r.sym, r.tpDist));
        String fname = r.formula == null ? "V3 M5 (" + r.kind + ")"
                : "រូបមន្ត " + Formulas.NAMES[Formulas.index(r.formula)];
        Notification n = b.setContentTitle(side + " " + r.sym + " · " + fname + " · ចុចដើម្បីបើក MT5")
                .setContentText(text)
                .setStyle(new Notification.BigTextStyle().bigText(text))
                .setSmallIcon(R.drawable.ic_launcher)
                .setContentIntent(open)
                .setAutoCancel(true)
                .setDefaults(Notification.DEFAULT_LIGHTS)
                .setPriority(Notification.PRIORITY_HIGH)
                .build();
        NotificationManager nm = (NotificationManager) c.getSystemService(NOTIFICATION_SERVICE);
        nm.notify(nid, n);
    }
}
