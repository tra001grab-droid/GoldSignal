package com.chetra.goldsignal;

import android.app.AppOpsManager;
import android.app.usage.UsageEvents;
import android.app.usage.UsageStatsManager;
import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.graphics.PixelFormat;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.ScaleGestureDetector;
import android.view.View;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.Locale;

/**
 * Floating signal window drawn over other apps (e.g. MetaTrader 5).
 * Drag the top bar to move, tap the top bar to switch compact / full,
 * pinch with two fingers to resize. ✕ hides it (monitoring keeps running).
 * With "Usage access" granted it only appears while MetaTrader 5 is on screen.
 */
public class Overlay {

    private static final int GREEN = Color.parseColor("#4CD486");
    private static final int RED = Color.parseColor("#FF4D5E");
    private static final int GOLD = Color.parseColor("#F2B705");
    private static final int MUTED = Color.parseColor("#B0B0B0");

    private final Context ctx;
    private final WindowManager wm;
    private final SharedPreferences prefs;
    private final Handler main = new Handler(Looper.getMainLooper());

    private FrameLayout root;
    private LinearLayout body;
    private TextView tTitle, tSym, tSignal, tLevels, tInfo, tTimer, tCompact, tCompactT, tTrendC, tTrendF, tAdx;
    private LinearLayout rowC, rowF;
    private GradientDrawable bg;
    private WindowManager.LayoutParams lp;
    static final String MT5 = "net.metaquotes.metatrader5";

    private boolean wanted = false;    // user wants the window on
    private boolean attached = false;  // window currently added to the screen
    private boolean compact;
    private String fgPkg = null;
    private long lastQuery = 0;

    private final Runnable ticker = new Runnable() {
        @Override
        public void run() {
            updateVisibility();
            render();
            main.postDelayed(this, 1000);
        }
    };

    Overlay(Context c) {
        ctx = c;
        wm = (WindowManager) c.getSystemService(Context.WINDOW_SERVICE);
        prefs = SignalService.prefs(c);
    }

    static boolean allowed(Context c) {
        return Build.VERSION.SDK_INT < 23 || Settings.canDrawOverlays(c);
    }

    void show() {
        if (wanted || !allowed(ctx)) return;
        if (root == null) build();
        wanted = true;
        updateVisibility();
        main.removeCallbacks(ticker);
        main.post(ticker);
    }

    void hide() {
        wanted = false;
        main.removeCallbacks(ticker);
        detach();
    }

    boolean isShown() { return wanted; }

    private void attach() {
        if (attached) return;
        try {
            wm.addView(root, lp);
            attached = true;
        } catch (Exception ignored) {
        }
    }

    private void detach() {
        if (!attached) return;
        try { wm.removeView(root); } catch (Exception ignored) {}
        attached = false;
    }

    /** Show only while MT5 is in front (when usage access is granted). */
    private void updateVisibility() {
        if (!wanted) { detach(); return; }
        boolean vis = !usageGranted(ctx) || MT5.equals(foreground());
        if (vis) attach(); else detach();
    }

    static boolean usageGranted(Context c) {
        try {
            AppOpsManager ops = (AppOpsManager) c.getSystemService(Context.APP_OPS_SERVICE);
            int mode = ops.checkOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS,
                    android.os.Process.myUid(), c.getPackageName());
            return mode == AppOpsManager.MODE_ALLOWED;
        } catch (Exception e) {
            return false;
        }
    }

    private String foreground() {
        try {
            UsageStatsManager usm = (UsageStatsManager) ctx.getSystemService(Context.USAGE_STATS_SERVICE);
            long now = System.currentTimeMillis();
            long from = lastQuery == 0 ? now - 3_600_000L : lastQuery - 2000;
            UsageEvents ev = usm.queryEvents(from, now);
            UsageEvents.Event e = new UsageEvents.Event();
            while (ev.hasNextEvent()) {
                ev.getNextEvent(e);
                if (e.getEventType() == UsageEvents.Event.MOVE_TO_FOREGROUND) {
                    fgPkg = e.getPackageName();
                }
            }
            lastQuery = now;
        } catch (Exception ignored) {
        }
        return fgPkg;
    }

    // ---------------- build ----------------
    private void build() {
        compact = prefs.getBoolean("ov_compact", false);

        root = new FrameLayout(ctx);
        bg = new GradientDrawable();
        bg.setColor(Color.parseColor("#D9101010"));
        bg.setCornerRadius(dp(12));
        bg.setStroke(dp(2), GOLD);
        root.setBackground(bg);

        body = new LinearLayout(ctx);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(dp(10), dp(4), dp(10), dp(8));
        root.addView(body, new FrameLayout.LayoutParams(-1, -2));

        // top bar: drag to move, tap to toggle compact
        LinearLayout bar = new LinearLayout(ctx);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        tTitle = tv("⠿ Gold Signal", 12, GOLD, true);
        tTitle.setSingleLine(true);
        tTitle.setEllipsize(android.text.TextUtils.TruncateAt.END);
        bar.addView(tTitle, new LinearLayout.LayoutParams(0, dp(30), 1));
        tTitle.setGravity(Gravity.CENTER_VERTICAL);
        TextView close = tv("✕", 16, Color.WHITE, true);
        close.setGravity(Gravity.CENTER);
        close.setOnClickListener(v -> {
            prefs.edit().putBoolean("ov_on", false).apply();
            hide();
        });
        tSym = tv("XAUUSD", 12, Color.BLACK, true);
        tSym.setGravity(Gravity.CENTER);
        tSym.setPadding(dp(8), 0, dp(8), 0);
        GradientDrawable chip = new GradientDrawable();
        chip.setColor(GOLD);
        chip.setCornerRadius(dp(6));
        tSym.setBackground(chip);
        tSym.setOnClickListener(v -> {
            String s = "EURUSD".equals(prefs.getString("sym", "XAUUSD")) ? "XAUUSD" : "EURUSD";
            prefs.edit().putString("sym", s).putLong("lastBar", 0).putString("checked", "").apply();
            render();
            new Thread(() -> SignalService.check(ctx)).start();
        });
        LinearLayout.LayoutParams sl = new LinearLayout.LayoutParams(-2, dp(24));
        sl.rightMargin = dp(6);
        bar.addView(tSym, sl);

        bar.addView(close, new LinearLayout.LayoutParams(dp(32), dp(30)));
        body.addView(bar);
        bar.setOnTouchListener(new MoveListener());

        rowC = new LinearLayout(ctx);
        rowC.setGravity(Gravity.CENTER_VERTICAL);
        tCompact = tv("", 15, Color.WHITE, true);
        rowC.addView(tCompact);
        tTrendC = trendChip();
        rowC.addView(tTrendC, chipLp());
        tCompactT = tv("", 15, Color.WHITE, true);
        rowC.addView(tCompactT);
        body.addView(rowC);

        tSignal = tv("—", 30, Color.WHITE, true);
        body.addView(tSignal);
        tLevels = tv("", 13, Color.WHITE, false);
        body.addView(tLevels);
        rowF = new LinearLayout(ctx);
        rowF.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams rf = new LinearLayout.LayoutParams(-2, -2);
        rf.topMargin = dp(3);
        rf.bottomMargin = dp(3);
        tTrendF = trendChip();
        rowF.addView(tTrendF, chipLp());
        tAdx = tv("", 12, MUTED, false);
        rowF.addView(tAdx);
        body.addView(rowF, rf);
        tInfo = tv("", 12, MUTED, false);
        tInfo.setLineSpacing(0, 1.15f);
        body.addView(tInfo);
        tTimer = tv("", 12, GOLD, false);
        body.addView(tTimer);

        // pinch with two fingers anywhere on the window to resize
        ScaleGestureDetector pinch = new ScaleGestureDetector(ctx,
                new ScaleGestureDetector.SimpleOnScaleGestureListener() {
                    int sw, sh;
                    float total;

                    @Override
                    public boolean onScaleBegin(ScaleGestureDetector d) {
                        sw = lp.width;
                        sh = root.getHeight();
                        total = 1f;
                        return true;
                    }

                    @Override
                    public boolean onScale(ScaleGestureDetector d) {
                        total *= d.getScaleFactor();
                        int maxW = ctx.getResources().getDisplayMetrics().widthPixels;
                        lp.width = Math.max(dp(160), Math.min(maxW, (int) (sw * total)));
                        scaleText();
                        clamp();
                        if (attached) wm.updateViewLayout(root, lp);
                        return true;
                    }

                    @Override
                    public void onScaleEnd(ScaleGestureDetector d) {
                        SharedPreferences.Editor ed = prefs.edit().putInt("ov_w", lp.width);
                        ed.apply();
                    }
                });
        root.setOnTouchListener((v, e) -> {
            pinch.onTouchEvent(e);
            return true;
        });

        int type = Build.VERSION.SDK_INT >= 26
                ? WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                : WindowManager.LayoutParams.TYPE_PHONE;
        lp = new WindowManager.LayoutParams(
                prefs.getInt("ov_w", dp(230)),
                WindowManager.LayoutParams.WRAP_CONTENT,
                type,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
                PixelFormat.TRANSLUCENT);
        lp.gravity = Gravity.TOP | Gravity.START;
        lp.x = prefs.getInt("ov_x", dp(8));
        lp.y = prefs.getInt("ov_y", dp(150));
        clamp();
        applyMode();
    }

    private void applyMode() {
        int v = compact ? View.GONE : View.VISIBLE;
        tSignal.setVisibility(v);
        tLevels.setVisibility(v);
        tInfo.setVisibility(v);
        rowF.setVisibility(v);
        tTimer.setVisibility(v);
        rowC.setVisibility(compact ? View.VISIBLE : View.GONE);
        lp.height = WindowManager.LayoutParams.WRAP_CONTENT;
        scaleText();
        if (attached) wm.updateViewLayout(root, lp);
    }

    /** Text grows / shrinks with the window width. */
    private void scaleText() {
        float k = Math.max(0.75f, Math.min(2.2f, lp.width / (float) dp(230)));
        size(tSignal, 30 * k);
        size(tLevels, 13 * k);
        size(tInfo, 12 * k);
        size(tTimer, 12 * k);
        size(tCompact, 15 * k);
        size(tCompactT, 15 * k);
        size(tTrendC, 13 * k);
        size(tTrendF, 12 * k);
        size(tAdx, 12 * k);
    }

    // ---------------- content ----------------
    void render() {
        if (!attached) return;
        String checked = prefs.getString("checked", "");
        String sym = prefs.getString("sym", "XAUUSD");
        tSym.setText(sym + " ⇄");
        String tfe = "5m";
        String tfL = Strategy.label(tfe), trL = Strategy.label(prefs.getString("ttf", "15m"));
        String err = prefs.getString("error", "");
        int sig = prefs.getInt("signal", 0);
        float price = prefs.getFloat("price", 0);
        int trend = prefs.getInt("trend", 0);
        boolean open = prefs.getBoolean("open", true);

        long now = System.currentTimeMillis() / 1000;
        int secs = Strategy.seconds(tfe);
        long left = secs - (now % secs);
        String timer = String.format(Locale.US, "ទៀន %s បិទក្នុង %d:%02d", tfL, left / 60, left % 60);

        String sigText = sig > 0 ? "BUY" : sig < 0 ? "SELL" : "រង់ចាំ";
        int col = sig > 0 ? GREEN : sig < 0 ? RED : Color.WHITE;
        bg.setStroke(dp(2), sig > 0 ? GREEN : sig < 0 ? RED : GOLD);

        String tr = trend > 0 ? "▲" : trend < 0 ? "▼" : "—";
        String chipTxt = trL + " " + (checked.isEmpty() ? "…" : tr);
        tTrendC.setText(chipTxt);
        tTrendF.setText(chipTxt);

        if (checked.isEmpty()) {
            tSignal.setText("…");
            tSignal.setTextColor(Color.WHITE);
            tLevels.setText("កំពុងទាញតម្លៃ");
            tInfo.setText("");
            tCompact.setText("… កំពុងទាញតម្លៃ");
            tCompactT.setText("");
            tAdx.setText("");
            tTimer.setText(timer);
            return;
        }

        tSignal.setText(sigText);
        tSignal.setTextColor(col);
        if (sig != 0) {
            tLevels.setText(String.format(Locale.US, "SL -%s · TP +%s",
                    Strategy.dist(sym, prefs.getFloat("sld", 0)), Strategy.dist(sym, prefs.getFloat("tpd", 0))));
        } else {
            tLevels.setText(open ? "គ្មានសញ្ញាលើទៀនដែលទើបបិទ" : "ទីផ្សារមាសបិទ");
        }
        tAdx.setText(String.format(Locale.US, "ADX %.0f · RSI %.0f",
                prefs.getFloat("adx", 0), prefs.getFloat("rsi", 0)));
        String info = String.format(Locale.US, "របៀប %s · ពិនិត្យ %s",
                prefs.getInt("mode", 0) == 1 ? "លឿន" : "V3", checked);
        if (!err.isEmpty()) info += "\n" + err;
        tInfo.setText(info);
        tInfo.setTextColor(err.isEmpty() ? MUTED : RED);
        tTimer.setText(timer);

        tCompact.setText(sigText + " ·");
        tCompact.setTextColor(col);
        tCompactT.setText(String.format(Locale.US, "· %d:%02d", left / 60, left % 60));
    }

    // ---------------- touch ----------------
    private class MoveListener implements View.OnTouchListener {
        int sx, sy;
        float tx, ty;
        boolean moved;

        @Override
        public boolean onTouch(View v, MotionEvent e) {
            switch (e.getAction()) {
                case MotionEvent.ACTION_DOWN:
                    sx = lp.x; sy = lp.y;
                    tx = e.getRawX(); ty = e.getRawY();
                    moved = false;
                    return true;
                case MotionEvent.ACTION_MOVE:
                    int dx = (int) (e.getRawX() - tx), dy = (int) (e.getRawY() - ty);
                    if (Math.abs(dx) > dp(5) || Math.abs(dy) > dp(5)) moved = true;
                    if (moved) {
                        lp.x = sx + dx;
                        lp.y = sy + dy;
                        clamp();
                        if (attached) wm.updateViewLayout(root, lp);
                    }
                    return true;
                case MotionEvent.ACTION_UP:
                    if (moved) {
                        prefs.edit().putInt("ov_x", lp.x).putInt("ov_y", lp.y).apply();
                    } else {
                        compact = !compact;
                        prefs.edit().putBoolean("ov_compact", compact).apply();
                        applyMode();
                        render();
                    }
                    return true;
            }
            return false;
        }
    }

    /** Keep the window below the status bar and fully on screen. */
    private void clamp() {
        android.util.DisplayMetrics dm = ctx.getResources().getDisplayMetrics();
        int h = root != null && root.getHeight() > 0 ? root.getHeight() : dp(60);
        lp.x = Math.max(0, Math.min(lp.x, dm.widthPixels - lp.width));
        lp.y = Math.max(statusBar(), Math.min(lp.y, dm.heightPixels - h - dp(48)));
    }

    private int statusBar() {
        int id = ctx.getResources().getIdentifier("status_bar_height", "dimen", "android");
        return id > 0 ? ctx.getResources().getDimensionPixelSize(id) : dp(24);
    }

    /** Tappable trend-filter chip: M15 -> M1 -> M5 -> M15. */
    private TextView trendChip() {
        TextView t = tv("M15", 13, Color.WHITE, true);
        t.setGravity(Gravity.CENTER);
        t.setPadding(dp(7), dp(1), dp(7), dp(1));
        GradientDrawable d = new GradientDrawable();
        d.setColor(Color.parseColor("#33FFFFFF"));
        d.setStroke(dp(1), Color.WHITE);
        d.setCornerRadius(dp(6));
        t.setBackground(d);
        t.setOnClickListener(v -> {
            String n = Strategy.nextTf(prefs.getString("ttf", "15m"));
            prefs.edit().putString("ttf", n).putLong("lastBar", 0).putString("checked", "").apply();
            render();
            new Thread(() -> SignalService.check(ctx)).start();
        });
        return t;
    }

    private LinearLayout.LayoutParams chipLp() {
        LinearLayout.LayoutParams l = new LinearLayout.LayoutParams(-2, -2);
        l.leftMargin = dp(4);
        l.rightMargin = dp(4);
        return l;
    }

    // ---------------- helpers ----------------
    private TextView tv(String s, int sp, int color, boolean bold) {
        TextView t = new TextView(ctx);
        t.setText(s);
        t.setTextSize(sp);
        t.setTextColor(color);
        t.setSingleLine(false);
        if (bold) t.setTypeface(null, Typeface.BOLD);
        return t;
    }

    private static void size(TextView t, float sp) {
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
    }

    private int dp(int v) {
        return Math.round(v * ctx.getResources().getDisplayMetrics().density);
    }
}
