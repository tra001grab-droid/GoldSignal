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
        prefs(c).edit().putString("sym", s).putLong("lastBar", 0).putString("checked", "").apply();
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
        try {
            boolean fast = false; // V3 only
            String sym = p.getString("sym", "XAUUSD");
            Strategy.Result r = Strategy.evaluate(sym, !fast);
            // block an opposite signal within 30 min of the last one
            String blocked = "";
            long nowMs = System.currentTimeMillis();
            int lastSide = p.getInt("lastSide_" + sym, 0);
            long lastMs = p.getLong("lastSigMs_" + sym, 0);
            if (r.signal != 0 && r.signal == -lastSide && nowMs - lastMs < 30 * 60_000L) {
                long mins = (nowMs - lastMs) / 60_000L;
                blocked = String.format(Locale.US, "បិទសញ្ញា %s ព្រោះ %s ទើបចេញ %d នាទីមុន (ទីផ្សាររេ)",
                        r.signal > 0 ? "BUY" : "SELL", lastSide > 0 ? "BUY" : "SELL", mins);
                r.signal = 0;
            }
            p.edit().putString("blocked", blocked).apply();
            p.edit()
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
                    .apply();

            long last = p.getLong("lastBar", 0);
            if (r.signal != 0 && r.marketOpen && r.barTime != last) {
                p.edit().putLong("lastBar", r.barTime)
                        .putInt("lastSide_" + sym, r.signal)
                        .putLong("lastSigMs_" + sym, nowMs).apply();
                String side = r.signal > 0 ? "BUY" : "SELL";
                String line = String.format(Locale.US,
                        "%s  %s %s (%s)  SL -%s  TP +%s",
                        new SimpleDateFormat("dd/MM HH:mm", Locale.US).format(new Date()),
                        r.sym, side, r.kind,
                        Strategy.dist(r.sym, r.slDist), Strategy.dist(r.sym, r.tpDist));
                String hist = p.getString("history", "");
                String[] old = hist.isEmpty() ? new String[0] : hist.split("\n");
                StringBuilder sb = new StringBuilder(line);
                for (int i = 0; i < Math.min(old.length, 19); i++) sb.append("\n").append(old[i]);
                p.edit().putString("history", sb.toString()).apply();
                notifySignal(c, side, r);
                alert(c);
            }
            return r;
        } catch (Exception e) {
            p.edit().putString("checked", now)
                    .putString("error", "មិនអាចទាញតម្លៃបាន: " + e.getClass().getSimpleName())
                    .apply();
            return null;
        }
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
        PendingIntent open = PendingIntent.getActivity(c, 1, new Intent(c, MainActivity.class), fl);
        String text = String.format(Locale.US,
                "SL ចម្ងាយ %s · TP ចម្ងាយ %s ពីតម្លៃចូលក្នុង MT5",
                Strategy.dist(r.sym, r.slDist), Strategy.dist(r.sym, r.tpDist));
        Notification n = b.setContentTitle("សញ្ញា " + side + " " + r.sym + " M5 (" + r.kind + ")")
                .setContentText(text)
                .setStyle(new Notification.BigTextStyle().bigText(text))
                .setSmallIcon(R.drawable.ic_launcher)
                .setContentIntent(open)
                .setAutoCancel(true)
                .setDefaults(Notification.DEFAULT_SOUND | Notification.DEFAULT_LIGHTS)
                .setPriority(Notification.PRIORITY_HIGH)
                .build();
        NotificationManager nm = (NotificationManager) c.getSystemService(NOTIFICATION_SERVICE);
        nm.notify((int) (System.currentTimeMillis() % 100000) + 100, n);
    }
}
