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
    static final String CH_SIGNAL = "signals";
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
        if (alive || !prefs(c).getBoolean("want_run", false)) return;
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
            check(SignalService.this);
            scanAll(SignalService.this);
            scanFormulas(SignalService.this);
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
        nm.createNotificationChannel(new NotificationChannel(
                CH_SIGNAL, "សញ្ញា Buy/Sell", NotificationManager.IMPORTANCE_HIGH));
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

    /** Runs the strategy once, stores the result, and notifies on a new signal. */
    static Strategy.Result check(Context c) {
        SharedPreferences p = prefs(c);
        String now = new SimpleDateFormat("HH:mm:ss", Locale.US).format(new Date());
        String sym = p.getString("sym", "XAUUSD");
        try {
            Strategy.Result r = Strategy.evaluate(sym, true);
            String blocked = process(c, r);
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
            if (r.signal != 0 && Formulas.supports(sym) && !p.getBoolean("f_v3", true)) r.signal = 0;
            String showKind = "V3";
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
                Strategy.Result r = Strategy.evaluate(sym, true);
                process(c, r);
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
        if (r.formula == null && Formulas.supports(sym) && !p.getBoolean("f_v3", true)) return blocked;
        if (r.formula == null && r.signal != 0 && r.signal == -lastSide && nowMs - lastMs < 30 * 60_000L) {
            long mins = (nowMs - lastMs) / 60_000L;
            blocked = String.format(Locale.US, "បិទសញ្ញា %s ព្រោះ %s ទើបចេញ %d នាទីមុន (ទីផ្សាររេ)",
                    r.signal > 0 ? "BUY" : "SELL", lastSide > 0 ? "BUY" : "SELL", mins);
            r.signal = 0;
        }
        if (r.signal != 0 && r.marketOpen && r.barTime != p.getLong("lastBar_" + key, 0)) {
            SharedPreferences.Editor ed0 = p.edit().putLong("lastBar_" + key, r.barTime);
            if (r.formula == null) ed0.putInt("lastSide_" + sym, r.signal);
            ed0.apply();
            if (r.formula == null) p.edit().putLong("lastSigMs_" + sym, nowMs).apply();
            String side = r.signal > 0 ? "BUY" : "SELL";
            String line = String.format(Locale.US,
                    "%s  %s %s (%s)  SL -%s  TP +%s",
                    new SimpleDateFormat("dd/MM HH:mm", Locale.US).format(new Date()),
                    sym, side, r.formula == null ? "V3 " + r.kind : "រូបមន្ត " + Formulas.SHORT[Formulas.index(r.formula)],
                    Strategy.dist(sym, r.slDist), Strategy.dist(sym, r.tpDist));
            String hist = p.getString("history", "");
            String[] old = hist.isEmpty() ? new String[0] : hist.split("\n");
            StringBuilder sb = new StringBuilder(line);
            for (int i = 0; i < Math.min(old.length, 29); i++) sb.append("\n").append(old[i]);
            p.edit().putString("history", sb.toString()).apply();
            notifySignal(c, side, r);
            alert(c);
        }
        return blocked;
    }

    /** Vibrate 3 times as an ALARM, so it still buzzes when the phone is on silent / vibrate-off. */
    /** Vibrate + "beep beep" 3 times on the ALARM channel, in the background. */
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
                : "រូបមន្ត " + Formulas.NAMES[Formulas.index(r.formula)].replace("H1", Formulas.label(Formulas.tf));
        Notification n = b.setContentTitle(side + " " + r.sym + " · " + fname + " · ចុចដើម្បីបើក MT5")
                .setContentText(text)
                .setStyle(new Notification.BigTextStyle().bigText(text))
                .setSmallIcon(R.drawable.ic_launcher)
                .setContentIntent(open)
                .setAutoCancel(true)
                .setDefaults(Notification.DEFAULT_SOUND | Notification.DEFAULT_LIGHTS)
                .setPriority(Notification.PRIORITY_HIGH)
                .build();
        NotificationManager nm = (NotificationManager) c.getSystemService(NOTIFICATION_SERVICE);
        nm.notify(nid, n);
    }
}
