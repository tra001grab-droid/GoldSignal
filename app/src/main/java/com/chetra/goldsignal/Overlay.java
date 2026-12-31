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
    private TextView tTitle, tSym, tSignal, tLevels, tInfo, tTimer, tCompact;
    private TextView tLotL, tLot, tNote;
    private LinearLayout table, picker, rowCopy;
    private TextView cSL, cTP, tShot, tAna, tSBo;
    private String copySL = "", copyTP = "", lastSigKey = "init";
    private final TextView[] cellL = new TextView[6], cellV = new TextView[6];
    private GradientDrawable bg;
    private WindowManager.LayoutParams lp;
    static final String MT5 = "net.metaquotes.metatrader5";

    private boolean wanted = false;    // user wants the window on
    private boolean attached = false;  // window currently added to the screen
    // bubble: double-tap the top bar to shrink the window into a small round button
    private boolean bubble;
    private TextView bubbleView;
    private WindowManager.LayoutParams lpB;
    private long lastTap;
    private final Runnable singleTap = new Runnable() {
        @Override public void run() { toggleCompact(); }
    };

    private void toggleCompact() {
        compact = !compact;
        prefs.edit().putBoolean("ov_compact", compact).apply();
        applyMode();
        render();
    }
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
            if (bubble) wm.addView(bubbleView, lpB); else wm.addView(root, lp);
            attached = true;
        } catch (Exception ignored) {
        }
    }

    private void detach() {
        if (!attached) return;
        try { wm.removeView(bubble ? bubbleView : root); } catch (Exception ignored) {}
        attached = false;
    }

    private void setBubble(boolean on) {
        if (on == bubble) return;
        boolean was = attached;
        detach();
        bubble = on;
        prefs.edit().putBoolean("ov_bubble", on).apply();
        if (was) attach();
        if (!on) { applyMode(); render(); } else updateBubble();
    }

    private void buildBubble() {
        bubbleView = tv("⠿", 18, Color.BLACK, true);
        bubbleView.setGravity(Gravity.CENTER);
        int type = Build.VERSION.SDK_INT >= 26
                ? WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                : WindowManager.LayoutParams.TYPE_PHONE;
        lpB = new WindowManager.LayoutParams(dp(56), dp(56), type,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON,
                PixelFormat.TRANSLUCENT);
        lpB.gravity = Gravity.TOP | Gravity.START;
        lpB.x = prefs.getInt("ob_x", dp(8));
        lpB.y = prefs.getInt("ob_y", dp(200));
        bubbleView.setOnTouchListener(new View.OnTouchListener() {
            int sx, sy; float tx, ty; boolean moved;
            @Override public boolean onTouch(View v, MotionEvent e) {
                switch (e.getAction()) {
                    case MotionEvent.ACTION_DOWN:
                        sx = lpB.x; sy = lpB.y; tx = e.getRawX(); ty = e.getRawY(); moved = false; return true;
                    case MotionEvent.ACTION_MOVE:
                        int dx = (int) (e.getRawX() - tx), dy = (int) (e.getRawY() - ty);
                        if (Math.abs(dx) > dp(5) || Math.abs(dy) > dp(5)) moved = true;
                        if (moved) {
                            android.util.DisplayMetrics dm = ctx.getResources().getDisplayMetrics();
                            lpB.x = Math.max(0, Math.min(sx + dx, dm.widthPixels - lpB.width));
                            lpB.y = Math.max(statusBar(), Math.min(sy + dy, dm.heightPixels - lpB.height - dp(48)));
                            if (attached) wm.updateViewLayout(bubbleView, lpB);
                        }
                        return true;
                    case MotionEvent.ACTION_UP:
                        if (moved) prefs.edit().putInt("ob_x", lpB.x).putInt("ob_y", lpB.y).apply();
                        else setBubble(false);           // tap: open the window again
                        return true;
                }
                return false;
            }
        });
        updateBubble();
    }

    /** Bubble colour = current signal: green BUY, red SELL, gold none. */
    private void updateBubble() {
        if (bubbleView == null) return;
        int sig = prefs.getInt("signal", 0);
        GradientDrawable g = new GradientDrawable();
        g.setShape(GradientDrawable.OVAL);
        g.setColor(sig > 0 ? GREEN : sig < 0 ? RED : GOLD);
        g.setStroke(dp(2), Color.parseColor("#1A1A1A"));
        bubbleView.setBackground(g);
        bubbleView.setText(sig > 0 ? "B" : sig < 0 ? "S" : "G");
        bubbleView.setTextColor(sig != 0 ? Color.WHITE : Color.BLACK);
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
        bubble = prefs.getBoolean("ov_bubble", false);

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
            colorPicker();
            picker.setVisibility(picker.getVisibility() == View.VISIBLE ? View.GONE : View.VISIBLE);
            if (attached && !bubble) wm.updateViewLayout(root, lp);
        });
        LinearLayout.LayoutParams sl = new LinearLayout.LayoutParams(-2, dp(24));
        sl.rightMargin = dp(6);
        bar.addView(tSym, sl);
        bar.addView(close, new LinearLayout.LayoutParams(dp(32), dp(30)));
        body.addView(bar);
        bar.setOnTouchListener(new MoveListener());

        // symbol picker (tap the yellow chip to open)
        picker = new LinearLayout(ctx);
        picker.setOrientation(LinearLayout.VERTICAL);
        picker.setVisibility(View.GONE);
        String[] names = Syms.names();
        LinearLayout prow = null;
        for (int i = 0; i < names.length; i++) {
            if (i % 3 == 0) {
                prow = new LinearLayout(ctx);
                picker.addView(prow);
            }
            final String nm = names[i];
            TextView c = tv(nm, 11, Color.WHITE, true);
            c.setGravity(Gravity.CENTER);
            GradientDrawable cb = new GradientDrawable();
            cb.setColor(Color.parseColor("#333333"));
            cb.setCornerRadius(dp(6));
            c.setBackground(cb);
            pickChip.put(nm, c);
            c.setOnClickListener(v -> {
                picker.setVisibility(View.GONE);
                SignalService.setSym(ctx, nm);
                render();
                if (attached && !bubble) wm.updateViewLayout(root, lp);
            });
            c.setMinHeight(dp(28));
            c.setLineSpacing(0, 0.9f);
            LinearLayout.LayoutParams cl = new LinearLayout.LayoutParams(0, -2, 1);
            cl.setMargins(dp(2), dp(2), dp(2), dp(2));
            prow.addView(c, cl);
        }
        body.addView(picker);

        tCompact = tv("", 15, Color.WHITE, true);
        LinearLayout rowC2 = new LinearLayout(ctx);
        rowC2.setGravity(Gravity.CENTER_VERTICAL);
        rowC2.addView(tCompact, new LinearLayout.LayoutParams(0, -2, 1));
        tShot = copyChip(GOLD);
        tShot.setText(prefs.getBoolean("an_auto", true) ? "🔄 Auto" : "📷 វិភាគ");
        tShot.setOnClickListener(v -> { anaManual = System.currentTimeMillis() + 180_000; analyzeNow(); });
        // press and hold 📷: switch automatic analysis on / off
        tShot.setOnLongClickListener(v -> {
            boolean on = !prefs.getBoolean("an_auto", true);
            prefs.edit().putBoolean("an_auto", on).apply();
            android.widget.Toast.makeText(ctx, on ? "វិភាគស្វ័យប្រវត្តិ: បើក (រៀងរាល់ ១ នាទី)"
                    : "វិភាគស្វ័យប្រវត្តិ: បិទ", android.widget.Toast.LENGTH_SHORT).show();
            tShot.setText(on ? "🔄 Auto" : "📷 វិភាគ");
            if (on) analyzeNow();
            return true;
        });
        rowC2.addView(tShot, new LinearLayout.LayoutParams(-2, -2));
        body.addView(rowC2);
        tAna = tv("", 12, Color.WHITE, true);
        tAna.setVisibility(View.GONE);
        body.addView(tAna);
        tSBo = tv("", 11, GOLD, false);
        tSBo.setVisibility(View.GONE);
        body.addView(tSBo);

        // compact: SL / TP chips, tap to copy
        rowCopy = new LinearLayout(ctx);
        rowCopy.setVisibility(View.GONE);
        cSL = copyChip(RED);
        cTP = copyChip(GREEN);
        cSL.setOnClickListener(v -> copy("SL", copySL));
        cTP.setOnClickListener(v -> copy("TP", copyTP));
        LinearLayout.LayoutParams cl1 = new LinearLayout.LayoutParams(0, -2, 1);
        cl1.setMargins(0, dp(4), dp(3), 0);
        LinearLayout.LayoutParams cl2 = new LinearLayout.LayoutParams(0, -2, 1);
        cl2.setMargins(dp(3), dp(4), 0, 0);
        rowCopy.addView(cSL, cl1);
        rowCopy.addView(cTP, cl2);
        body.addView(rowCopy);

        tSignal = tv("—", 30, Color.WHITE, true);
        body.addView(tSignal);
        tLevels = tv("", 13, Color.WHITE, false);
        body.addView(tLevels);

        // lot table (same as the lot calculator)
        table = new LinearLayout(ctx);
        table.setOrientation(LinearLayout.VERTICAL);
        table.setPadding(0, dp(6), 0, dp(4));
        tLotL = tv("ទំហំ Lot ដែលត្រូវដាក់", 11, MUTED, false);
        table.addView(tLotL);
        tLot = tv("0.00", 34, RED, true);
        table.addView(tLot);
        tNote = tv("", 10, MUTED, false);
        table.addView(tNote);
        for (int r = 0; r < 3; r++) {
            View line = new View(ctx);
            line.setBackgroundColor(Color.parseColor("#33FFFFFF"));
            LinearLayout.LayoutParams ll = new LinearLayout.LayoutParams(-1, 1);
            ll.topMargin = dp(5);
            ll.bottomMargin = dp(3);
            table.addView(line, ll);
            LinearLayout row = new LinearLayout(ctx);
            for (int c = 0; c < 2; c++) {
                int i = r * 2 + c;
                LinearLayout cell = new LinearLayout(ctx);
                cell.setOrientation(LinearLayout.VERTICAL);
                cellL[i] = tv("", 10, MUTED, false);
                final int ci = i;
                cell.setOnClickListener(v -> {
                    if (ci == 0) copy("TP", copyTP);
                    else if (ci == 1) copy("SL", copySL);
                });
                cellV[i] = tv("", 15, Color.WHITE, true);
                cell.addView(cellL[i]);
                cell.addView(cellV[i]);
                row.addView(cell, new LinearLayout.LayoutParams(0, -2, 1));
            }
            table.addView(row);
        }
        body.addView(table);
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
                        if (attached && !bubble) wm.updateViewLayout(root, lp);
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
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                        | WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON,
                PixelFormat.TRANSLUCENT);
        lp.gravity = Gravity.TOP | Gravity.START;
        lp.x = prefs.getInt("ov_x", dp(8));
        lp.y = prefs.getInt("ov_y", dp(150));
        clamp();
        applyMode();
        buildBubble();
    }

    private TextView copyChip(int color) {
        TextView t = tv("", 13, color, true);
        t.setGravity(Gravity.CENTER);
        t.setPadding(dp(6), dp(5), dp(6), dp(5));
        GradientDrawable g = new GradientDrawable();
        g.setColor(Color.parseColor("#2A2A2A"));
        g.setStroke(dp(1), color);
        g.setCornerRadius(dp(6));
        t.setBackground(g);
        return t;
    }

    /** Copy a number to the clipboard so it can be pasted into MT5. */
    private void copy(String what, String val) {
        if (val == null || val.isEmpty()) return;
        try {
            android.content.ClipboardManager cm =
                    (android.content.ClipboardManager) ctx.getSystemService(Context.CLIPBOARD_SERVICE);
            cm.setPrimaryClip(android.content.ClipData.newPlainText(what, val));
            android.widget.Toast.makeText(ctx, "បានចម្លង " + what + " " + val, android.widget.Toast.LENGTH_SHORT).show();
        } catch (Exception ignored) {
        }
    }

    /** 📷: analyse the shown symbol right now and show BUY / SELL / wait for 3 minutes. */
    private volatile boolean anaBusy;
    private long anaLast;
    private final java.util.HashMap<String, TextView> pickChip = new java.util.HashMap<>();
    private long anaManual;

    /** Colour each symbol in the picker: green = BUY, red = SELL, gold = formulas disagree, grey = none. */
    private void colorPicker() {
        long now = System.currentTimeMillis();
        for (java.util.Map.Entry<String, TextView> e : pickChip.entrySet()) {
            String sym = e.getKey();
            boolean buy = false, sell = false;
            long at = 0;
            for (String id : Formulas.IDS) {
                if (!Formulas.on(prefs, id)) continue;
                String k = sym + "_" + id;
                int sg = prefs.getLong("fexp_" + k, 0) > now ? prefs.getInt("fsig_" + k, 0) : 0;
                if (sg > 0) buy = true; else if (sg < 0) sell = true;
                if (sg != 0) at = Math.max(at, prefs.getLong("sigMs_" + k, 0));
            }
            String sc = prefs.getString("scan_" + sym, "");          // V3 M5
            if (prefs.getBoolean("f_v3", true)) {
                if (sc.endsWith("BUY")) buy = true; else if (sc.endsWith("SELL")) sell = true;
                if (sc.endsWith("BUY") || sc.endsWith("SELL")) at = Math.max(at, prefs.getLong("sigMs_" + sym, 0));
            }
            int bgc = buy && sell ? Color.parseColor("#7A5C00") : buy ? Color.parseColor("#1B5E20")
                    : sell ? Color.parseColor("#8E1C1C") : Color.parseColor("#333333");
            GradientDrawable cb = new GradientDrawable();
            cb.setColor(bgc);
            cb.setCornerRadius(dp(6));
            if (sym.equals(prefs.getString("sym", ""))) cb.setStroke(dp(2), GOLD);
            e.getValue().setBackground(cb);
            String tm = at > 0 ? "\n" + new java.text.SimpleDateFormat("HH:mm", Locale.US).format(new java.util.Date(at)) : "";
            e.getValue().setText(sym + (buy && sell ? " ±" : buy ? " ▲" : sell ? " ▼" : "") + tm);
        }
    }   // a 📷 tap shows the result for 3 min; otherwise only beside a formula signal

    private void analyzeNow() {
        if (anaBusy) return;
        anaBusy = true;
        anaLast = System.currentTimeMillis();
        final String asym = prefs.getString("sym", "XAUUSD");
        tShot.setText("⏳ …");
        new Thread(() -> {
            String msg = null;
            try {
                Strategy.Result r = Formulas.analyze(asym);
                prefs.edit().putString("an_sym", asym)
                        .putInt("an_sig", r.signal)
                        .putInt("an_sum", r.trend)
                        .putString("an_txt", r.kind)
                        .putString("an_note", r.note)
                        .putFloat("an_sld", (float) r.slDist)
                        .putFloat("an_tpd", (float) r.tpDist)
                        .putLong("an_until", System.currentTimeMillis()
                                + (prefs.getBoolean("an_auto", true) ? 600_000 : 180_000))
                        .apply();
            } catch (Exception e) {
                msg = "វិភាគមិនបាន: " + e.getClass().getSimpleName();
            }
            final String m = msg;
            main.post(() -> {
                anaBusy = false;
                tShot.setText(prefs.getBoolean("an_auto", true) ? "🔄 Auto" : "📷 វិភាគ");
                if (m != null && !prefs.getBoolean("an_auto", true)) android.widget.Toast.makeText(ctx, m, android.widget.Toast.LENGTH_SHORT).show();
                render();
                if (attached && !bubble) wm.updateViewLayout(root, lp);
            });
        }).start();
    }

    private void applyMode() {
        int v = compact ? View.GONE : View.VISIBLE;
        tSignal.setVisibility(v);
        tLevels.setVisibility(v);
        tInfo.setVisibility(v);
        tTimer.setVisibility(v);
        table.setVisibility(compact || prefs.getInt("signal", 0) == 0 ? View.GONE : View.VISIBLE);
        tCompact.setVisibility(compact ? View.VISIBLE : View.GONE);
        rowCopy.setVisibility(prefs.getInt("signal", 0) != 0 ? View.VISIBLE : View.GONE);
        lp.height = WindowManager.LayoutParams.WRAP_CONTENT;
        scaleText();
        if (attached && !bubble) wm.updateViewLayout(root, lp);
    }

    /** Text grows / shrinks with the window width. */
    private void scaleText() {
        float k = Math.max(0.75f, Math.min(2.2f, lp.width / (float) dp(230)));
        size(tSignal, 30 * k);
        size(tLevels, 13 * k);
        size(tInfo, 12 * k);
        size(tTimer, 12 * k);
        size(tCompact, 15 * k);
        size(cSL, 13 * k);
        size(tShot, 13 * k);
        size(tAna, 12 * k);
        size(tSBo, 11 * k);
        size(cTP, 13 * k);
        size(tLotL, 11 * k);
        size(tLot, 34 * k);
        size(tNote, 10 * k);
        for (int i = 0; i < 6; i++) {
            size(cellL[i], 10 * k);
            size(cellV[i], 15 * k);
        }
    }

    // ---------------- content ----------------
    void render() {
        if (!attached) return;
        if (bubble) {                                   // small round button: colour only; a new signal opens the window
            updateBubble();
            int bs = prefs.getInt("signal", 0);
            String bk = bs == 0 ? "" : prefs.getString("rsym", "") + bs + prefs.getString("showKind", "");
            if (!bk.equals(lastSigKey)) {
                boolean fresh = !bk.isEmpty() && !lastSigKey.equals("init");
                lastSigKey = bk;
                if (fresh) setBubble(false);
            }
            return;
        }
        String checked = prefs.getString("checked", "");
        String sym = prefs.getString("sym", "XAUUSD");
        tSym.setText(sym + " ⇄");
        if (picker.getVisibility() == View.VISIBLE) colorPicker();
        // automatic 📷: every minute, and right away when the symbol changes
        if (prefs.getBoolean("an_auto", true) && !anaBusy
                && (System.currentTimeMillis() - anaLast > 60_000
                    || (!sym.equals(prefs.getString("an_sym", "")) && System.currentTimeMillis() - anaLast > 10_000)))
            analyzeNow();
        String err = prefs.getString("error", "");
        int sig = prefs.getInt("signal", 0);
        float price = prefs.getFloat("price", 0);
        int trend = prefs.getInt("trend", 0);
        boolean open = prefs.getBoolean("open", true);

        long now = System.currentTimeMillis() / 1000;
        long left = 300 - (now % 300);
        String timer = String.format(Locale.US, "ទៀន M5 បិទក្នុង %d:%02d", left / 60, left % 60);

        // a new signal shows the small window; tap the top bar to open the big one
        String sigKey = sig == 0 ? "" : prefs.getString("rsym", sym) + sig + prefs.getString("showKind", "");
        if (!sigKey.equals(lastSigKey)) {
            boolean fresh = !sigKey.isEmpty() && !lastSigKey.equals("init");
            lastSigKey = sigKey;
            if (fresh && !compact) {
                compact = true;
                prefs.edit().putBoolean("ov_compact", true).apply();
                applyMode();
            }
        }
        String csym = prefs.getString("rsym", sym);
        double[] cpv = Strategy.prices(prefs, csym, sig);
        if (sig != 0) {
            if (cpv != null) {
                copySL = Strategy.fmtPrice(csym, cpv[1]);
                copyTP = Strategy.fmtPrice(csym, cpv[2]);
            } else {
                copySL = copyTP = "";   // never copy a distance: it is not a price for MT5
            }
            cSL.setText(cpv != null ? "SL " + copySL + " ⧉" : "SL: កំពុងរកតម្លៃ…");
            cTP.setText(cpv != null ? "TP " + copyTP + " ⧉" : "TP: កំពុងរកតម្លៃ…");
        } else {
            copySL = copyTP = "";
        }
        // 📷 analysis result (3 minutes)
        boolean ana = prefs.getLong("an_until", 0) > System.currentTimeMillis()
                && prefs.getString("an_sym", "").equals(sym)
                && (sig != 0 || anaManual > System.currentTimeMillis());
        if (ana) {
            int as = prefs.getInt("an_sig", 0), sum = prefs.getInt("an_sum", 0);
            String note = prefs.getString("an_note", "");
            tAna.setText("📷 " + sym + ": " + (!note.isEmpty() ? note : as > 0 ? "BUY" : as < 0 ? "SELL" : "រង់ចាំ")
                    + " (" + (sum > 0 ? "+" : "") + sum + "/5) · " + prefs.getString("an_txt", "")
                    + (sig != 0 && sum * sig <= -4 ? "\n🔕 មិនស្របខ្លាំង · មិនរោទ៍ · គួររំលង"
                            : sig != 0 && as == -sig ? "\n⚠ មិនស្របបន្តិច · ប្រយ័ត្ន" : ""));
            tAna.setTextColor(!note.isEmpty() ? GOLD : as > 0 ? GREEN : as < 0 ? RED : Color.WHITE);
            tAna.setVisibility(View.VISIBLE);
            if (sig == 0 && as != 0) {
                double[] apv = Strategy.prices(prefs, sym, as, prefs.getFloat("an_sld", 0), prefs.getFloat("an_tpd", 0));
                copySL = apv != null ? Strategy.fmtPrice(sym, apv[1]) : "";
                copyTP = apv != null ? Strategy.fmtPrice(sym, apv[2]) : "";
                cSL.setText(apv != null ? "SL " + copySL + " ⧉" : "SL: កំពុងរកតម្លៃ…");
                cTP.setText(apv != null ? "TP " + copyTP + " ⧉" : "TP: កំពុងរកតម្លៃ…");
            }
        } else {
            tAna.setVisibility(View.GONE);
        }
        // 6 Session Breakout v3 line (XAUUSD only)
        String sbs = prefs.getString("sb_state", "");
        if ("XAUUSD".equals(sym) && prefs.getBoolean("f_sb", true) && !sbs.isEmpty()
                && !"WAITING_RANGE".equals(sbs) && !"SKIPPED".equals(sbs)) {   // only when v3 has orders / a result
            String t = "6 Session v3: " + sbs + (SessionBreakout.approx(sbs) ? " (approximate)" : "")
                    + (prefs.getBoolean("sb_atrunv", false) && !"SKIPPED".equals(sbs) ? " · ATR unverified" : "");
            if ("SKIPPED".equals(sbs)) t += " (" + SessionBreakout.reasonKh(prefs.getString("sb_reason", "")) + ")";
            String od = SignalService.sbOrders(prefs);
            if (!od.isEmpty() && !"WAITING_RANGE".equals(sbs) && !"SKIPPED".equals(sbs)) t += "\n" + od;
            tSBo.setText(t);
            tSBo.setVisibility(View.VISIBLE);
        } else {
            tSBo.setVisibility(View.GONE);
        }
        String lvs = prefs.getString("lv_" + sym, "");
        if (!lvs.isEmpty()) {
            String cur = tSBo.getVisibility() == View.VISIBLE ? tSBo.getText().toString() + "\n" : "";
            tSBo.setText(cur + "🔔 " + lvs);
            tSBo.setVisibility(View.VISIBLE);
        }
        boolean showCopy = sig != 0 || (ana && prefs.getInt("an_sig", 0) != 0);
        rowCopy.setVisibility(showCopy ? View.VISIBLE : View.GONE);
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
            table.setVisibility(View.GONE);
            return;
        }

        tSignal.setText(sigText);
        tSignal.setTextColor(col);
        if (sig != 0) {
            String lv = Strategy.levels(prefs, prefs.getString("rsym", sym), sig);
            String d = String.format(Locale.US, "SL -%s · TP +%s",
                    Strategy.dist(sym, prefs.getFloat("sld", 0)), Strategy.dist(sym, prefs.getFloat("tpd", 0)));
            tLevels.setText(lv != null ? lv + "\n(" + d + ")" : d);
        } else {
            String bl = prefs.getString("blocked", "");
            tLevels.setText(!bl.isEmpty() ? bl : open ? "គ្មានសញ្ញាលើទៀនដែលទើបបិទ" : "ទីផ្សារបិទ");
        }
        String info = String.format(Locale.US, "M15 %s · ADX %.0f · RSI %.0f\nសញ្ញាពី %s · ពិនិត្យ %s",
                tr, prefs.getFloat("adx", 0), prefs.getFloat("rsi", 0),
                prefs.getString("showKind", "—"), checked);
        String fl = SignalService.formulaLine(prefs, prefs.getString("rsym", sym));
        if (!fl.isEmpty()) info += "\nរូបមន្ត: " + fl;
        if (Syms.get(prefs.getString("rsym", sym)).delayed) info += "\n⚠ តម្លៃ " + prefs.getString("rsym", sym) + " យឺត ~10 នាទី";
        if (!err.isEmpty()) info += "\n" + err;
        tInfo.setText(info);
        tInfo.setTextColor(err.isEmpty() ? MUTED : RED);
        tTimer.setText(timer);

        Lot lot = sig != 0 ? Lot.from(prefs, prefs.getString("rsym", sym)) : null;
        table.setVisibility(compact || lot == null ? View.GONE : View.VISIBLE);
        if (lot != null) {
            tLot.setText(lot.lotText());
            tNote.setText(lot.note());
            tNote.setTextColor(lot.warn() ? RED : MUTED);
            String[][] rows = lot.rows();
            for (int i = 0; i < 6; i++) {
                cellL[i].setText(rows[i][0]);
                cellV[i].setText(rows[i][1]);
                cellV[i].setTextColor(i == 2 ? RED : i == 3 ? GREEN : Color.WHITE);
            }
            String ls = prefs.getString("rsym", sym);
            double[] pv = Strategy.prices(prefs, ls, sig);
            if (pv != null) {
                cellL[0].setText("TP · " + rows[0][1] + " · ចុចចម្លង ⧉");
                cellV[0].setText(Strategy.fmtPrice(ls, pv[2]));
                cellV[0].setTextColor(GREEN);
                cellL[1].setText("SL · " + rows[1][1] + " · ចុចចម្លង ⧉");
                cellV[1].setText(Strategy.fmtPrice(ls, pv[1]));
                cellV[1].setTextColor(RED);
            }
        }

        tCompact.setText(String.format(Locale.US, "%s%s · M15 %s · %d:%02d",
                sigText, lot != null ? " " + lot.lotText() : "", tr, left / 60, left % 60));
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
                        clamp();
                        if (attached && !bubble) wm.updateViewLayout(root, lp);
                    }
                    return true;
                case MotionEvent.ACTION_UP:
                    if (moved) {
                        prefs.edit().putInt("ov_x", lp.x).putInt("ov_y", lp.y).apply();
                    } else {
                        long t = System.currentTimeMillis();
                        if (t - lastTap < 350) {                // double tap: shrink to the round button
                            main.removeCallbacks(singleTap);
                            lastTap = 0;
                            setBubble(true);
                        } else {                                // single tap: compact / full (after a short wait)
                            lastTap = t;
                            main.postDelayed(singleTap, 350);
                        }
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
