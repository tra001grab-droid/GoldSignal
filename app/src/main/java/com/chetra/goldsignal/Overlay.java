package com.chetra.goldsignal;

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
import android.view.View;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.Locale;

/**
 * Floating signal window drawn over other apps (e.g. MetaTrader 5).
 * Drag the top bar to move, tap the top bar to switch compact / full,
 * drag the corner (◢) to resize. ✕ hides it (monitoring keeps running).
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
    private TextView tTitle, tSignal, tLevels, tInfo, tTimer, tCompact;
    private GradientDrawable bg;
    private WindowManager.LayoutParams lp;
    private boolean shown = false;
    private boolean compact;

    private final Runnable ticker = new Runnable() {
        @Override
        public void run() {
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
        if (shown || !allowed(ctx)) return;
        build();
        try {
            wm.addView(root, lp);
            shown = true;
            main.post(ticker);
        } catch (Exception ignored) {
        }
    }

    void hide() {
        main.removeCallbacks(ticker);
        if (shown) {
            try { wm.removeView(root); } catch (Exception ignored) {}
        }
        shown = false;
    }

    boolean isShown() { return shown; }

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
        root.addView(body, new FrameLayout.LayoutParams(-1, -1));

        // top bar: drag to move, tap to toggle compact
        LinearLayout bar = new LinearLayout(ctx);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        tTitle = tv("⠿ Gold Signal", 12, GOLD, true);
        bar.addView(tTitle, new LinearLayout.LayoutParams(0, dp(30), 1));
        tTitle.setGravity(Gravity.CENTER_VERTICAL);
        TextView close = tv("✕", 16, Color.WHITE, true);
        close.setGravity(Gravity.CENTER);
        close.setOnClickListener(v -> {
            prefs.edit().putBoolean("ov_on", false).apply();
            hide();
        });
        bar.addView(close, new LinearLayout.LayoutParams(dp(32), dp(30)));
        body.addView(bar);
        bar.setOnTouchListener(new MoveListener());

        tCompact = tv("", 15, Color.WHITE, true);
        body.addView(tCompact);

        tSignal = tv("—", 30, Color.WHITE, true);
        body.addView(tSignal);
        tLevels = tv("", 13, Color.WHITE, false);
        body.addView(tLevels);
        tInfo = tv("", 12, MUTED, false);
        tInfo.setLineSpacing(0, 1.15f);
        body.addView(tInfo);
        tTimer = tv("", 12, GOLD, false);
        body.addView(tTimer);

        // resize handle bottom-right
        TextView grip = tv("◢", 18, GOLD, true);
        grip.setGravity(Gravity.BOTTOM | Gravity.END);
        grip.setPadding(0, 0, dp(4), 0);
        FrameLayout.LayoutParams gl = new FrameLayout.LayoutParams(dp(36), dp(36));
        gl.gravity = Gravity.BOTTOM | Gravity.END;
        root.addView(grip, gl);
        grip.setOnTouchListener(new ResizeListener());

        int type = Build.VERSION.SDK_INT >= 26
                ? WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                : WindowManager.LayoutParams.TYPE_PHONE;
        lp = new WindowManager.LayoutParams(
                prefs.getInt("ov_w", dp(230)),
                prefs.getInt("ov_h", dp(190)),
                type,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                        | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                PixelFormat.TRANSLUCENT);
        lp.gravity = Gravity.TOP | Gravity.START;
        lp.x = prefs.getInt("ov_x", dp(8));
        lp.y = prefs.getInt("ov_y", dp(150));
        applyMode();
    }

    private void applyMode() {
        int v = compact ? View.GONE : View.VISIBLE;
        tSignal.setVisibility(v);
        tLevels.setVisibility(v);
        tInfo.setVisibility(v);
        tTimer.setVisibility(v);
        tCompact.setVisibility(compact ? View.VISIBLE : View.GONE);
        if (compact) {
            lp.height = WindowManager.LayoutParams.WRAP_CONTENT;
        } else {
            lp.height = prefs.getInt("ov_h", dp(190));
        }
        scaleText();
        if (shown) wm.updateViewLayout(root, lp);
    }

    /** Text grows / shrinks with the window width. */
    private void scaleText() {
        float k = Math.max(0.75f, Math.min(2.2f, lp.width / (float) dp(230)));
        size(tSignal, 30 * k);
        size(tLevels, 13 * k);
        size(tInfo, 12 * k);
        size(tTimer, 12 * k);
        size(tCompact, 15 * k);
    }

    // ---------------- content ----------------
    void render() {
        if (!shown) return;
        String checked = prefs.getString("checked", "");
        String err = prefs.getString("error", "");
        int sig = prefs.getInt("signal", 0);
        float price = prefs.getFloat("price", 0);
        int trend = prefs.getInt("trend", 0);
        boolean open = prefs.getBoolean("open", true);

        long now = System.currentTimeMillis() / 1000;
        long left = 300 - (now % 300);
        String timer = String.format(Locale.US, "ទៀន M5 បិទក្នុង %d:%02d", left / 60, left % 60);

        String sigText = sig > 0 ? "BUY" : sig < 0 ? "SELL" : "រង់ចាំ";
        int col = sig > 0 ? GREEN : sig < 0 ? RED : Color.WHITE;
        bg.setStroke(dp(2), sig > 0 ? GREEN : sig < 0 ? RED : GOLD);

        String tr = trend > 0 ? "▲" : trend < 0 ? "▼" : "—";

        if (checked.isEmpty()) {
            tSignal.setText("…");
            tSignal.setTextColor(Color.WHITE);
            tLevels.setText("កំពុងទាញតម្លៃ");
            tInfo.setText("");
            tCompact.setText("… កំពុងទាញតម្លៃ");
            tTimer.setText(timer);
            return;
        }

        tSignal.setText(String.format(Locale.US, "%s  %.2f", sigText, price));
        tSignal.setTextColor(col);
        if (sig != 0) {
            tLevels.setText(String.format(Locale.US, "SL %.2f · TP %.2f",
                    prefs.getFloat("sl", 0), prefs.getFloat("tp", 0)));
        } else {
            tLevels.setText(open ? "គ្មានសញ្ញាលើទៀនដែលទើបបិទ" : "ទីផ្សារមាសបិទ");
        }
        String info = String.format(Locale.US, "M15 %s · ADX %.0f · RSI %.0f\nពិនិត្យ %s",
                tr, prefs.getFloat("adx", 0), prefs.getFloat("rsi", 0), checked);
        if (!err.isEmpty()) info += "\n" + err;
        tInfo.setText(info);
        tInfo.setTextColor(err.isEmpty() ? MUTED : RED);
        tTimer.setText(timer);

        tCompact.setText(String.format(Locale.US, "%s %.2f · M15 %s · %d:%02d",
                sigText, price, tr, left / 60, left % 60));
        tCompact.setTextColor(col);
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
                        wm.updateViewLayout(root, lp);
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

    private class ResizeListener implements View.OnTouchListener {
        int sw, sh;
        float tx, ty;

        @Override
        public boolean onTouch(View v, MotionEvent e) {
            switch (e.getAction()) {
                case MotionEvent.ACTION_DOWN:
                    sw = lp.width;
                    sh = root.getHeight();
                    tx = e.getRawX(); ty = e.getRawY();
                    return true;
                case MotionEvent.ACTION_MOVE:
                    lp.width = Math.max(dp(160), sw + (int) (e.getRawX() - tx));
                    if (!compact) lp.height = Math.max(dp(110), sh + (int) (e.getRawY() - ty));
                    scaleText();
                    wm.updateViewLayout(root, lp);
                    return true;
                case MotionEvent.ACTION_UP:
                    SharedPreferences.Editor ed = prefs.edit().putInt("ov_w", lp.width);
                    if (!compact) ed.putInt("ov_h", lp.height);
                    ed.apply();
                    return true;
            }
            return false;
        }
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
