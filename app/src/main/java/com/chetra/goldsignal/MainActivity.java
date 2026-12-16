package com.chetra.goldsignal;

import android.Manifest;
import android.app.Activity;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.Typeface;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.net.Uri;
import android.provider.Settings;
import android.widget.Toast;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.Locale;

public class MainActivity extends Activity {

    private static final int GOLD = Color.parseColor("#F2B705");
    private static final int GREEN = Color.parseColor("#4CD486");
    private static final int RED = Color.parseColor("#FF4D5E");
    private static final int MUTED = Color.parseColor("#9A9A9A");
    private static final int BG = Color.parseColor("#0E0E0E");

    private final Handler ui = new Handler(Looper.getMainLooper());
    private TextView tStatus, tSignal, tLevels, tPrice, tStats, tHistory;
    private Button bStart, bOverlay, bUsage, bMode, bSym, bTf;

    private final Runnable refresher = new Runnable() {
        @Override
        public void run() {
            render();
            ui.postDelayed(this, 2000);
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(BG);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        int pad = dp(20);
        root.setPadding(pad, dp(36), pad, pad);
        scroll.addView(root);

        TextView title = text("Gold Signal", 30, GOLD, true);
        root.addView(title);
        root.addView(text("ច្បាប់ V3 · EMA 5/13 + RSI + តម្រងនិន្នាការ", 13, MUTED, false));

        tStatus = text("", 13, MUTED, false);
        tStatus.setPadding(0, dp(10), 0, 0);
        root.addView(tStatus);

        tSignal = text("—", 44, Color.WHITE, true);
        tSignal.setPadding(0, dp(18), 0, 0);
        root.addView(tSignal);

        tLevels = text("", 16, Color.WHITE, false);
        root.addView(tLevels);

        tPrice = text("", 22, Color.WHITE, true);
        tPrice.setPadding(0, dp(16), 0, 0);
        root.addView(tPrice);

        tStats = text("", 15, Color.WHITE, false);
        tStats.setLineSpacing(0, 1.3f);
        tStats.setPadding(0, dp(6), 0, dp(16));
        root.addView(tStats);

        bStart = button("", GOLD, Color.BLACK);
        bStart.setOnClickListener(v -> toggle());
        root.addView(bStart);

        bMode = button("", Color.parseColor("#2A2A2A"), Color.WHITE);
        bMode.setTextSize(14);
        bMode.setOnClickListener(v -> {
            SharedPreferences sp = SignalService.prefs(this);
            int m = sp.getInt("mode", 0) == 1 ? 0 : 1;
            sp.edit().putInt("mode", m).apply();
            render();
            new Thread(() -> {
                SignalService.check(getApplicationContext());
                ui.post(this::render);
            }).start();
        });
        LinearLayout.LayoutParams lm = new LinearLayout.LayoutParams(-1, dp(52));
        lm.topMargin = dp(10);
        root.addView(bMode, lm);

        bSym = button("", Color.parseColor("#2A2A2A"), GOLD);
        bSym.setTextSize(14);
        bSym.setOnClickListener(v -> {
            SharedPreferences sp = SignalService.prefs(this);
            String s = "EURUSD".equals(sp.getString("sym", "XAUUSD")) ? "XAUUSD" : "EURUSD";
            sp.edit().putString("sym", s).putLong("lastBar", 0).putString("checked", "").apply();
            render();
            new Thread(() -> {
                SignalService.check(getApplicationContext());
                ui.post(this::render);
            }).start();
        });
        LinearLayout.LayoutParams ls = new LinearLayout.LayoutParams(-1, dp(52));
        ls.topMargin = dp(10);
        root.addView(bSym, ls);

        bTf = button("", Color.parseColor("#2A2A2A"), Color.WHITE);
        bTf.setTextSize(14);
        bTf.setOnClickListener(v -> {
            SharedPreferences sp = SignalService.prefs(this);
            String t = Strategy.nextTf(sp.getString("tf", "5m"));
            sp.edit().putString("tf", t).putLong("lastBar", 0).putString("checked", "").apply();
            render();
            new Thread(() -> {
                SignalService.check(getApplicationContext());
                ui.post(this::render);
            }).start();
        });
        LinearLayout.LayoutParams lt = new LinearLayout.LayoutParams(-1, dp(52));
        lt.topMargin = dp(10);
        root.addView(bTf, lt);

        bOverlay = button("", Color.parseColor("#3A2F00"), GOLD);
        bOverlay.setOnClickListener(v -> toggleOverlay());
        LinearLayout.LayoutParams lo = new LinearLayout.LayoutParams(-1, dp(52));
        lo.topMargin = dp(10);
        root.addView(bOverlay, lo);

        bUsage = button("", Color.parseColor("#1F1F1F"), MUTED);
        bUsage.setTextSize(13);
        bUsage.setOnClickListener(v -> {
            Toast.makeText(this, "រក Gold Signal ក្នុងបញ្ជី ហើយបើក Usage access",
                    Toast.LENGTH_LONG).show();
            startActivity(new Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS));
        });
        LinearLayout.LayoutParams lu = new LinearLayout.LayoutParams(-1, dp(46));
        lu.topMargin = dp(6);
        root.addView(bUsage, lu);

        Button bNow = button("ពិនិត្យឥឡូវ", Color.parseColor("#2A2A2A"), Color.WHITE);
        bNow.setOnClickListener(v -> {
            tStatus.setText("កំពុងទាញតម្លៃ...");
            new Thread(() -> {
                SignalService.check(getApplicationContext());
                ui.post(this::render);
            }).start();
        });
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, dp(52));
        lp.topMargin = dp(10);
        root.addView(bNow, lp);

        TextView hTitle = text("សញ្ញាចុងក្រោយ", 17, Color.WHITE, true);
        hTitle.setPadding(0, dp(24), 0, dp(6));
        root.addView(hTitle);
        tHistory = text("", 13, MUTED, false);
        tHistory.setTypeface(Typeface.MONOSPACE);
        tHistory.setLineSpacing(0, 1.35f);
        root.addView(tHistory);

        TextView note = text(
                "តម្លៃមកពី PAXG/USDT (Binance) ដែលជិតនឹងតម្លៃមាស តែអាចខុសពីតម្លៃ broker របស់អ្នកបន្តិច។ "
                        + "App នេះមិនបើក order ទេ ហើយគ្មានតម្រងព័ត៌មាន USD ដូច EA ឡើយ។ "
                        + "សូមពិនិត្យតម្លៃក្នុង MT5 មុនចូល។ ឧបករណ៍សិក្សា មិនមែនដំបូន្មានវិនិយោគទេ។",
                12, MUTED, false);
        note.setPadding(0, dp(24), 0, 0);
        root.addView(note);

        setContentView(scroll);

        if (Build.VERSION.SDK_INT >= 33
                && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, 1);
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        ui.post(refresher);
    }

    @Override
    protected void onPause() {
        ui.removeCallbacks(refresher);
        super.onPause();
    }

    private void toggle() {
        boolean running = SignalService.prefs(this).getBoolean("running", false);
        Intent i = new Intent(this, SignalService.class);
        if (running) {
            i.setAction(SignalService.ACTION_STOP);
            startService(i);
        } else if (Build.VERSION.SDK_INT >= 26) {
            startForegroundService(i);
        } else {
            startService(i);
        }
        ui.postDelayed(this::render, 600);
    }

    private void toggleOverlay() {
        SharedPreferences p = SignalService.prefs(this);
        boolean running = p.getBoolean("running", false);
        boolean on = running && p.getBoolean("ov_on", true);
        if (on) {
            startService(new Intent(this, SignalService.class)
                    .setAction(SignalService.ACTION_OVERLAY_HIDE));
            ui.postDelayed(this::render, 400);
            return;
        }
        if (!Overlay.allowed(this)) {
            Toast.makeText(this, "សូមបើក \"Display over other apps\" ឱ្យ Gold Signal រួចចុចម្តងទៀត",
                    Toast.LENGTH_LONG).show();
            startActivity(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                    Uri.parse("package:" + getPackageName())));
            return;
        }
        p.edit().putBoolean("ov_on", true).apply();
        Intent i = new Intent(this, SignalService.class).setAction(SignalService.ACTION_OVERLAY_SHOW);
        if (Build.VERSION.SDK_INT >= 26) startForegroundService(i);
        else startService(i);
        Intent mt5 = getPackageManager().getLaunchIntentForPackage("net.metaquotes.metatrader5");
        if (mt5 != null) startActivity(mt5);
    }

    private void render() {
        SharedPreferences p = SignalService.prefs(this);
        boolean running = p.getBoolean("running", false);
        bOverlay.setText(running && p.getBoolean("ov_on", true)
                ? "លាក់ផ្ទាំងអណ្តែត"
                : "បង្ហាញផ្ទាំងអណ្តែតលើ MT5");
        bUsage.setText(Overlay.usageGranted(this)
                ? "✓ ផ្ទាំងអណ្តែតបង្ហាញតែលើ MT5"
                : "អនុញ្ញាតឱ្យផ្ទាំងលាក់ពេលចេញពី MT5");
        String tf0 = p.getString("tf", "5m");
        bTf.setText("Timeframe: " + Strategy.label(tf0) + " (និន្នាការ "
                + Strategy.label(Strategy.trendTf(tf0)) + ") · ចុចដើម្បីប្តូរ");
        bSym.setText("សញ្ញាសម្រាប់: " + p.getString("sym", "XAUUSD") + " · ចុចដើម្បីប្តូរ");
        bMode.setText(p.getInt("mode", 0) == 1
                ? "របៀប: លឿន (គ្មានតម្រងនិន្នាការ) · ចុចដើម្បីប្តូរ"
                : "របៀប: តឹងរ៉ឹង V3 (មានតម្រងនិន្នាការ) · ចុចដើម្បីប្តូរ");
        bStart.setText(running ? "បិទការតាមដាន" : "ចាប់ផ្តើមតាមដាន (ជូនដំណឹង)");

        String err = p.getString("error", "");
        String checked = p.getString("checked", "");
        boolean open = p.getBoolean("open", true);
        StringBuilder st = new StringBuilder(running ? "● កំពុងតាមដាន" : "○ មិនទាន់តាមដាន");
        if (!checked.isEmpty()) st.append(" · ពិនិត្យចុងក្រោយ ").append(checked);
        if (!open) st.append("\nទីផ្សារមាសបិទ (ចុងសប្តាហ៍) · គ្មានការជូនដំណឹង");
        if (!err.isEmpty()) st.append("\n").append(err);
        tStatus.setText(st.toString());
        tStatus.setTextColor(err.isEmpty() ? MUTED : RED);

        if (checked.isEmpty()) {
            tSignal.setText("—");
            tLevels.setText("ចុច \"ពិនិត្យឥឡូវ\" ឬចាប់ផ្តើមតាមដាន");
            return;
        }

        int sig = p.getInt("signal", 0);
        float price = p.getFloat("price", 0);
        String rs = p.getString("rsym", p.getString("sym", "XAUUSD"));
        if (sig > 0) {
            tSignal.setText("BUY");
            tSignal.setTextColor(GREEN);
        } else if (sig < 0) {
            tSignal.setText("SELL");
            tSignal.setTextColor(RED);
        } else {
            tSignal.setText("រង់ចាំ");
            tSignal.setTextColor(Color.WHITE);
        }
        if (sig != 0) {
            tLevels.setText(String.format(Locale.US, "SL ចម្ងាយ %s · TP ចម្ងាយ %s\nវាស់ពីតម្លៃចូលក្នុង MT5 · ខាតបើប៉ះ SL ≈ $%.2f នៅ 0.01 lot",
                    Strategy.dist(rs, p.getFloat("sld", 0)), Strategy.dist(rs, p.getFloat("tpd", 0)),
                    Strategy.money001(rs, p.getFloat("sld", 0))));
        } else {
            tLevels.setText("គ្មានសញ្ញាលើទៀនដែលទើបបិទ");
        }

        tPrice.setText(String.format(Locale.US, "%s ≈ %s (អាចខុសពីតម្លៃ MT5)",
                Strategy.pairFor(rs), Strategy.fmtPrice(rs, price)));

        String rtf = p.getString("rtf", "5m");
        String eL = Strategy.label(rtf), tL = Strategy.label(Strategy.trendTf(rtf));
        int trend = p.getInt("trend", 0);
        String tr = trend > 0 ? "ឡើង ▲" : trend < 0 ? "ចុះ ▼" : "អព្យាក្រឹត (ADX ទាប ឬគ្មានទិស)";
        tStats.setText(String.format(Locale.US,
                "និន្នាការ %s: %s\nADX: %.1f (ត្រូវ ≥ 16)\nRSI %s: %.1f\nEMA5 %s · EMA13 %s\nATR %s: %s",
                tL, tr, p.getFloat("adx", 0), eL, p.getFloat("rsi", 0),
                Strategy.fmtPrice(rs, p.getFloat("fast", 0)), Strategy.fmtPrice(rs, p.getFloat("slow", 0)),
                eL, Strategy.dist(rs, p.getFloat("atr", 0))));

        String hist = p.getString("history", "");
        tHistory.setText(hist.isEmpty() ? "មិនទាន់មានសញ្ញា" : hist);
    }

    private TextView text(String s, int sp, int color, boolean bold) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(sp);
        t.setTextColor(color);
        if (bold) t.setTypeface(null, Typeface.BOLD);
        return t;
    }

    private Button button(String s, int bg, int fg) {
        Button b = new Button(this);
        b.setText(s);
        b.setAllCaps(false);
        b.setTextSize(16);
        b.setTextColor(fg);
        b.setBackgroundColor(bg);
        b.setLayoutParams(new LinearLayout.LayoutParams(-1, dp(52)));
        return b;
    }

    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }
}
