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
import android.widget.EditText;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.view.View;
import android.graphics.drawable.GradientDrawable;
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
    private Button bLotMode, bStart, bOverlay, bUsage, bSym, bSound, bVib;
    private TextView tVol, tCal;
    private final Button[] fBtns = new Button[4];
    private TextView tSB, tLv, tLvTitle, tRE, tPV;
    private EditText eHi, eLo, eAtr;
    private String filledAtr = "";
    private Button bPin, bHL, bMM, bJump;
    private TextView tForm;
    private Button bTf;
    private final Button[] watchBtns = new Button[Syms.names().length];
    private LinearLayout lotBox;
    private TextView tLot, tLotNote, tDir;
    private final TextView[] cellL = new TextView[6], cellV = new TextView[6];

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
        if (!License.ok(this)) {                       // code required (first run / paused / other device)
            startActivity(new Intent(this, LicenseActivity.class));
            finish();
            return;
        }
        new Thread(() -> {                             // re-check online; lock right away if paused
            if (!License.check(this, true)) runOnUiThread(() -> {
                SignalService.prefs(this).edit().putBoolean("want_run", false).apply();
                stopService(new Intent(this, SignalService.class));
                startActivity(new Intent(this, LicenseActivity.class));
                finish();
            });
        }).start();

        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(BG);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        int pad = dp(20);
        root.setPadding(pad, dp(36), pad, pad);
        scroll.addView(root);

        TextView title = text("Gold Signal", 30, GOLD, true);
        root.addView(title);
        root.addView(text("ច្បាប់ V3 · M5 · EMA 5/13 + RSI + តម្រង M15", 13, MUTED, false));

        tStatus = text("", 13, MUTED, false);
        tStatus.setPadding(0, dp(10), 0, 0);
        root.addView(tStatus);

        tSignal = text("—", 44, Color.WHITE, true);
        tSignal.setPadding(0, dp(18), 0, 0);
        root.addView(tSignal);

        tLevels = text("", 16, Color.WHITE, false);
        root.addView(tLevels);

        // ---- lot table ----
        lotBox = new LinearLayout(this);
        lotBox.setOrientation(LinearLayout.VERTICAL);
        lotBox.setPadding(dp(14), dp(12), dp(14), dp(14));
        GradientDrawable box = new GradientDrawable();
        box.setColor(Color.parseColor("#161616"));
        box.setStroke(dp(1), Color.parseColor("#333333"));
        box.setCornerRadius(dp(10));
        lotBox.setBackground(box);
        LinearLayout.LayoutParams lb = new LinearLayout.LayoutParams(-1, -2);
        lb.topMargin = dp(14);
        root.addView(lotBox, lb);
        tDir = text("BUY", 14, Color.BLACK, true);
        tDir.setPadding(dp(10), dp(2), dp(10), dp(2));
        lotBox.addView(tDir, new LinearLayout.LayoutParams(-2, -2));
        TextView ll = text("ទំហំ Lot ដែលត្រូវដាក់", 14, MUTED, false);
        ll.setPadding(0, dp(8), 0, 0);
        lotBox.addView(ll);
        tLot = text("0.00", 64, RED, true);
        lotBox.addView(tLot);
        tLotNote = text("", 13, MUTED, false);
        lotBox.addView(tLotNote);
        for (int r = 0; r < 3; r++) {
            View line = new View(this);
            line.setBackgroundColor(Color.parseColor("#333333"));
            LinearLayout.LayoutParams lln = new LinearLayout.LayoutParams(-1, 1);
            lln.topMargin = dp(12);
            lln.bottomMargin = dp(8);
            lotBox.addView(line, lln);
            LinearLayout row = new LinearLayout(this);
            for (int c = 0; c < 2; c++) {
                int i = r * 2 + c;
                LinearLayout cell = new LinearLayout(this);
                cell.setOrientation(LinearLayout.VERTICAL);
                cellL[i] = text("", 13, MUTED, false);
                cellV[i] = text("", 22, Color.WHITE, true);
                cell.addView(cellL[i]);
                cell.addView(cellV[i]);
                row.addView(cell, new LinearLayout.LayoutParams(0, -2, 1));
            }
            lotBox.addView(row);
        }

        // ---- account settings for the lot table ----
        TextView aTitle = text("គណនីរបស់អ្នក (សម្រាប់គណនា Lot)", 15, Color.WHITE, true);
        aTitle.setPadding(0, dp(18), 0, dp(4));
        root.addView(aTitle);
        LinearLayout inRow = new LinearLayout(this);
        root.addView(inRow);
        inRow.addView(field("លុយក្នុងគណនី $", "bal", 3000f), new LinearLayout.LayoutParams(0, -2, 1.3f));
        inRow.addView(field("ប្រថុយ %", "risk", 1f), new LinearLayout.LayoutParams(0, -2, 1));
        bLotMode = button("", Color.parseColor("#2A2A2A"), GOLD);
        bLotMode.setTextSize(14);
        bLotMode.setOnClickListener(v -> {
            SharedPreferences sp = SignalService.prefs(this);
            sp.edit().putBoolean("fixed_lot", !sp.getBoolean("fixed_lot", true)).apply();
            render();
        });
        LinearLayout.LayoutParams llm = new LinearLayout.LayoutParams(-1, dp(48));
        llm.topMargin = dp(8);
        root.addView(bLotMode, llm);
        inRow.addView(field("Leverage 1:", "lev", 100f), new LinearLayout.LayoutParams(0, -2, 1));

        // ---- calibrate MT5 price so SL/TP can be shown as real prices ----
        TextView cTitle = text("កែតម្រូវតម្លៃតាម MT5 (ដើម្បីបង្ហាញ SL/TP ជាតម្លៃ)", 15, Color.WHITE, true);
        cTitle.setPadding(0, dp(18), 0, dp(2));
        root.addView(cTitle);
        tCal = text("", 12, MUTED, false);
        root.addView(tCal);
        LinearLayout cRow = new LinearLayout(this);
        cRow.setGravity(android.view.Gravity.CENTER_VERTICAL);
        root.addView(cRow);
        EditText eCal = new EditText(this);
        eCal.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_DECIMAL);
        eCal.setTextColor(Color.WHITE);
        eCal.setTextSize(18);
        eCal.setSingleLine(true);
        eCal.setHint("តម្លៃ SELL ក្នុង MT5");
        eCal.setHintTextColor(Color.parseColor("#666666"));
        cRow.addView(eCal, new LinearLayout.LayoutParams(0, -2, 1));
        Button bCal = button("កែតម្រូវ", GOLD, Color.BLACK);
        bCal.setTextSize(14);
        bCal.setOnClickListener(v -> {
            SharedPreferences sp = SignalService.prefs(this);
            String sym = sp.getString("sym", "XAUUSD");
            try {
                double mt5 = Double.parseDouble(eCal.getText().toString().trim());
                double src = sp.getFloat("price", 0);
                if (src <= 0 || !sp.getString("rsym", "").equals(sym)) {
                    Toast.makeText(this, "ចុច \"ពិនិត្យឥឡូវ\" សិន រួចសាកម្តងទៀត", Toast.LENGTH_LONG).show();
                    return;
                }
                double off = mt5 - src;
                if (Math.abs(off) > src * 0.03) {
                    Toast.makeText(this, "តម្លៃខុសគ្នាច្រើនពេក · ពិនិត្យថាវាយត្រូវនិមិត្តសញ្ញា " + sym, Toast.LENGTH_LONG).show();
                    return;
                }
                sp.edit().putFloat("off_" + sym, (float) off).apply();
                eCal.setText("");
                Toast.makeText(this, "រួចរាល់ · " + sym, Toast.LENGTH_SHORT).show();
                render();
            } catch (Exception e) {
                Toast.makeText(this, "វាយតម្លៃ SELL ដែលឃើញក្នុង MT5", Toast.LENGTH_LONG).show();
            }
        });
        cRow.addView(bCal, new LinearLayout.LayoutParams(dp(110), dp(48)));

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


        bSym = button("", Color.parseColor("#2A2A2A"), GOLD);
        bSym.setTextSize(14);
        bSym.setOnClickListener(v -> {
            String[] names = Syms.names();
            new android.app.AlertDialog.Builder(this)
                    .setTitle("ជ្រើសនិមិត្តសញ្ញា")
                    .setItems(names, (dlg, which) -> {
                        SignalService.setSym(getApplicationContext(), names[which]);
                        render();
                        ui.postDelayed(this::render, 2500);
                    })
                    .show();
        });
        LinearLayout.LayoutParams ls = new LinearLayout.LayoutParams(-1, dp(52));
        ls.topMargin = dp(10);
        root.addView(bSym, ls);

        // ---- symbols watched in the background ----
        TextView wTitle = text("តាមដានទាំងអស់ក្នុងពេលតែមួយ (ចុចដើម្បីបើក/បិទ)", 14, Color.WHITE, true);
        wTitle.setPadding(0, dp(14), 0, dp(4));
        root.addView(wTitle);
        String[] wn = Syms.names();
        LinearLayout wr = null;
        for (int i = 0; i < wn.length; i++) {
            if (i % 3 == 0) {
                wr = new LinearLayout(this);
                root.addView(wr);
            }
            final String nm = wn[i];
            Button wb = button(nm, Color.parseColor("#1F1F1F"), MUTED);
            wb.setTextSize(12);
            wb.setOnClickListener(v -> {
                SharedPreferences sp = SignalService.prefs(this);
                sp.edit().putBoolean("watch_" + nm, !Syms.watched(sp, nm)).apply();
                render();
            });
            // press and hold: if it has BUY/SELL, show it on the floating window and open MT5
            wb.setOnLongClickListener(v -> {
                if (sigText(SignalService.prefs(this), nm).isEmpty()) {
                    Toast.makeText(this, nm + ": គ្មាន BUY ឬ SELL ទេ", Toast.LENGTH_SHORT).show();
                } else {
                    startActivity(new Intent(this, OpenMt5Activity.class).putExtra("sym", nm)
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                }
                return true;
            });
            watchBtns[i] = wb;
            LinearLayout.LayoutParams wl = new LinearLayout.LayoutParams(0, dp(58), 1);
            wl.setMargins(dp(2), dp(3), dp(2), dp(3));
            wr.addView(wb, wl);
        }

        // ---- formulas for XAUUSD & EURUSD ----
        TextView fTitle = text("រូបមន្ត (គ្រប់និមិត្តសញ្ញា · ចុចដើម្បីបើក/បិទ)", 14, Color.WHITE, true);
        fTitle.setPadding(0, dp(14), 0, dp(4));
        root.addView(fTitle);
        String[] fids = {"v3", "f3", "f5", "sb"};
        String[] flab = {"V3 M5 XAU", "3 Supertrend H1", "5 MA 20/50 M15", "6 Session v3"};
        LinearLayout fr = null;
        for (int i = 0; i < fids.length; i++) {
            if (i % 3 == 0) {
                fr = new LinearLayout(this);
                root.addView(fr);
            }
            final String id = fids[i];
            final String flb = flab[i];
            Button fb = button(flb, Color.parseColor("#1F1F1F"), MUTED);
            fb.setTextSize(12);
            fb.setOnClickListener(v -> {
                SharedPreferences sp = SignalService.prefs(this);
                sp.edit().putBoolean("f_" + id, !Formulas.on(sp, id)).apply();
                render();
            });
            fBtns[i] = fb;
            LinearLayout.LayoutParams fl = new LinearLayout.LayoutParams(0, dp(46), 1);
            fl.setMargins(dp(2), dp(3), dp(2), dp(3));
            fr.addView(fb, fl);
        }
        bTf = button("", Color.parseColor("#2A2A2A"), GOLD);
        bTf.setTextSize(14);
        bTf.setOnClickListener(v -> {
            SharedPreferences sp = SignalService.prefs(this);
            float cur = sp.getFloat("f5_tp", 1.5f);
            float nx = cur < 1.25f ? 1.5f : cur < 1.75f ? 2f : 1f;
            sp.edit().putFloat("f5_tp", nx).apply();
            Formulas.f5tp = nx;
            render();
        });
        LinearLayout.LayoutParams ltf = new LinearLayout.LayoutParams(-1, dp(48));
        ltf.topMargin = dp(6);
        root.addView(bTf, ltf);
        bTf.setVisibility(View.GONE);   // TP fixed at 1:2
        tForm = text("", 12, MUTED, false);
        tForm.setLineSpacing(0, 1.3f);
        tForm.setPadding(0, dp(4), 0, 0);
        root.addView(tForm);

        // ---- alerts: pin bar + price levels ----
        TextView alT = text("🔔 ការជូនដំណឹង (មិនមែនសញ្ញា backtest)", 15, GOLD, true);
        alT.setPadding(0, dp(16), 0, dp(2));
        root.addView(alT);
        bPin = button("", Color.parseColor("#2A2A2A"), Color.WHITE);
        bPin.setTextSize(13);
        bPin.setOnClickListener(v -> {
            SharedPreferences sp = SignalService.prefs(this);
            sp.edit().putBoolean("pin_on", !sp.getBoolean("pin_on", true)).apply();
            render();
        });
        root.addView(bPin, new LinearLayout.LayoutParams(-1, dp(48)));
        bHL = button("", Color.parseColor("#2A2A2A"), Color.WHITE);
        bHL.setTextSize(13);
        bHL.setOnClickListener(v -> {
            SharedPreferences sp = SignalService.prefs(this);
            sp.edit().putBoolean("hl_on", !sp.getBoolean("hl_on", true)).apply();
            render();
        });
        LinearLayout.LayoutParams lhl = new LinearLayout.LayoutParams(-1, dp(56));
        lhl.topMargin = dp(4);
        root.addView(bHL, lhl);
        bMM = button("", Color.parseColor("#2A2A2A"), Color.WHITE);
        bMM.setTextSize(13);
        bMM.setOnClickListener(v -> {
            SharedPreferences sp = SignalService.prefs(this);
            sp.edit().putBoolean("mm_on", !sp.getBoolean("mm_on", true)).apply();
            render();
        });
        LinearLayout.LayoutParams lmm = new LinearLayout.LayoutParams(-1, dp(56));
        lmm.topMargin = dp(4);
        root.addView(bMM, lmm);
        bJump = button("", Color.parseColor("#2A2A2A"), Color.WHITE);
        bJump.setTextSize(13);
        bJump.setOnClickListener(v -> {
            SharedPreferences sp = SignalService.prefs(this);
            sp.edit().putBoolean("jump_mt5", !sp.getBoolean("jump_mt5", true)).apply();
            render();
        });
        LinearLayout.LayoutParams lj = new LinearLayout.LayoutParams(-1, dp(56));
        lj.topMargin = dp(4);
        root.addView(bJump, lj);
        tLvTitle = text("", 13, Color.WHITE, true);
        tLvTitle.setPadding(0, dp(8), 0, 0);
        root.addView(tLvTitle);
        LinearLayout lvRow = new LinearLayout(this);
        lvRow.setGravity(android.view.Gravity.CENTER_VERTICAL);
        root.addView(lvRow);
        final EditText eLv = new EditText(this);
        eLv.setInputType(InputType.TYPE_CLASS_TEXT);
        eLv.setTextColor(Color.WHITE);
        eLv.setTextSize(16);
        eLv.setSingleLine(true);
        eLv.setHint("ឧ. 3600, 3610");
        eLv.setHintTextColor(Color.parseColor("#666666"));
        lvRow.addView(eLv, new LinearLayout.LayoutParams(0, -2, 1));
        Button bLv = button("រក្សាទុក", GOLD, Color.BLACK);
        bLv.setTextSize(13);
        bLv.setOnClickListener(v -> {
            SharedPreferences sp = SignalService.prefs(this);
            String lsym = sp.getString("sym", "XAUUSD");
            java.util.ArrayList<Double> lv = new java.util.ArrayList<>();
            for (String part : eLv.getText().toString().split("[,\\s]+")) {
                try { if (!part.isEmpty()) lv.add(Double.parseDouble(part)); } catch (Exception ignored) {}
            }
            Alerts.saveLevels(sp, lsym, lv);
            eLv.setText("");
            Toast.makeText(this, lv.isEmpty() ? lsym + ": លុបកម្រិតទាំងអស់" : lsym + ": រក្សាទុក " + lv.size() + " កម្រិត",
                    Toast.LENGTH_SHORT).show();
            render();
        });
        lvRow.addView(bLv, new LinearLayout.LayoutParams(dp(100), dp(48)));
        tLv = text("", 12, MUTED, false);
        tLv.setLineSpacing(0, 1.3f);
        root.addView(tLv);

        // ---- Daily range estimate (ATR): a statistic, not a prediction, not a signal ----
        TextView reT = text("XAUUSD · ការប៉ាន់ស្មាន range ប្រចាំថ្ងៃ / Daily range estimate (ATR)", 15, Color.WHITE, true);
        reT.setPadding(0, dp(16), 0, dp(2));
        root.addView(reT);
        LinearLayout reRow = new LinearLayout(this);
        reRow.setGravity(android.view.Gravity.CENTER_VERTICAL);
        root.addView(reRow);
        reRow.addView(text("តម្លៃ XAUUSD (MT5):", 13, MUTED, false));
        final EditText ePx = new EditText(this);
        ePx.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_DECIMAL);
        ePx.setTextColor(Color.WHITE);
        ePx.setTextSize(16);
        ePx.setSingleLine(true);
        ePx.setHint("ទុកទទេ = តម្លៃ app");
        ePx.setHintTextColor(Color.parseColor("#666666"));
        if (SignalService.prefs(this).contains("re_mprice"))
            ePx.setText(Lot.num(SignalService.prefs(this).getFloat("re_mprice", 0)));
        ePx.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence c, int a, int b, int d) {}
            public void onTextChanged(CharSequence c, int a, int b, int d) {}
            public void afterTextChanged(Editable ed) {
                SharedPreferences sp = SignalService.prefs(MainActivity.this);
                try {
                    float v = Float.parseFloat(ed.toString().trim());
                    if (v > 0) sp.edit().putFloat("re_mprice", v).apply();
                    else sp.edit().remove("re_mprice").apply();
                } catch (Exception e) {
                    sp.edit().remove("re_mprice").apply();
                }
                render();
            }
        });
        reRow.addView(ePx, new LinearLayout.LayoutParams(0, -2, 1));
        tRE = text("", 14, Color.WHITE, false);
        tRE.setLineSpacing(0, 1.35f);
        root.addView(tRE);
        root.addView(text("ការប៉ាន់ស្មានផ្អែកលើស្ថិតិ ATR មិនប្រាប់ទិសដៅទេ /\n"
                + "Based on past ATR statistics. Does not show direction.\nNot financial advice.", 11, MUTED, false));

        // ---- Pivot Points (classic): same card, own section ----
        TextView pvT = text("Pivot Points (Classic)", 14, MUTED, true);
        pvT.setPadding(0, dp(12), 0, dp(2));
        root.addView(pvT);
        root.addView(text("ពី MT5: ក្រាប់ D1 → Data Window → ទៀនទី ២ ពីស្តាំ (ថ្ងៃមុនដែលបិទរួច)", 11, MUTED, false));
        LinearLayout pvRow = new LinearLayout(this);
        root.addView(pvRow);
        String[][] pvF = {{"Yesterday High (MT5)", "pv_mh"}, {"Yesterday Low (MT5)", "pv_ml"}, {"Yesterday Close (MT5)", "pv_mc"}};
        for (String[] pf : pvF) {
            final String pkey = pf[1];
            final EditText pe = new EditText(this);
            pe.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_DECIMAL);
            pe.setTextColor(Color.WHITE);
            pe.setTextSize(14);
            pe.setSingleLine(true);
            pe.setHint(pf[0]);
            pe.setHintTextColor(Color.parseColor("#666666"));
            SharedPreferences sp0 = SignalService.prefs(this);
            SignalService.resetStaleManual(sp0);
            if (sp0.contains(pkey)) pe.setText(SessionBreakout.p(SessionBreakout.cents(sp0.getFloat(pkey, 0))));
            pe.addTextChangedListener(new TextWatcher() {
                public void beforeTextChanged(CharSequence c, int a, int b, int d) {}
                public void onTextChanged(CharSequence c, int a, int b, int d) {}
                public void afterTextChanged(Editable ed) {
                    SharedPreferences sp = SignalService.prefs(MainActivity.this);
                    SharedPreferences.Editor e2 = sp.edit()
                            .putString("pv_mday", SignalService.serverDay(System.currentTimeMillis()));
                    try {
                        float v = Float.parseFloat(ed.toString().trim());
                        if (v > 0) e2.putFloat(pkey, v); else e2.remove(pkey);
                    } catch (Exception ex) {
                        e2.remove(pkey);
                    }
                    e2.apply();
                    render();
                }
            });
            pvRow.addView(pe, new LinearLayout.LayoutParams(0, -2, 1));
        }
        tPV = text("", 14, Color.parseColor("#BBBBBB"), false);
        tPV.setLineSpacing(0, 1.35f);
        root.addView(tPV);
        root.addView(text("Pivot = កម្រិតដែលអ្នក Trade ជាច្រើនមើល តម្លៃអាចប្រតិកម្ម ឬឆ្លងកាត់ /\n"
                + "Levels many traders watch; price may react or pass through.\nNot financial advice.", 11, MUTED, false));

        // ---- 6 XAUUSD v3 Session Breakout ----
        TextView sbT = text("6 · XAUUSD Session Breakout v3", 15, GOLD, true);
        sbT.setPadding(0, dp(16), 0, dp(2));
        root.addView(sbT);
        tSB = text("", 13, Color.WHITE, false);
        tSB.setLineSpacing(0, 1.3f);
        root.addView(tSB);
        String[][] sbCp = {{"BUY STOP", "sb_bE"}, {"SL", "sb_bSL"}, {"TP", "sb_bTP"},
                {"SELL STOP", "sb_sE"}, {"SL", "sb_sSL"}, {"TP", "sb_sTP"}};
        LinearLayout sbCr = null;
        for (int i = 0; i < sbCp.length; i++) {
            if (i % 3 == 0) {
                sbCr = new LinearLayout(this);
                root.addView(sbCr);
            }
            final String sbLab = sbCp[i][0], sbKey = sbCp[i][1];
            final boolean buySide = i < 3;
            Button sbB = button(sbLab + " ⧉", Color.parseColor("#1F1F1F"), buySide ? GREEN : RED);
            sbB.setTextSize(12);
            sbB.setOnClickListener(v -> {
                SharedPreferences sp = SignalService.prefs(this);
                if (!sp.getBoolean(buySide ? "sb_buyOn" : "sb_sellOn", false)) {
                    Toast.makeText(this, "គ្មាន order នេះថ្ងៃនេះ", Toast.LENGTH_SHORT).show();
                    return;
                }
                String val = SessionBreakout.p(sp.getLong(sbKey, 0));
                ((android.content.ClipboardManager) getSystemService(CLIPBOARD_SERVICE))
                        .setPrimaryClip(android.content.ClipData.newPlainText(sbLab, val));
                Toast.makeText(this, "បានចម្លង " + sbLab + " " + val, Toast.LENGTH_SHORT).show();
            });
            LinearLayout.LayoutParams sbCl = new LinearLayout.LayoutParams(0, dp(44), 1);
            sbCl.setMargins(dp(2), dp(3), dp(2), dp(3));
            sbCr.addView(sbB, sbCl);
        }
        // range typed from the user's own MT5 (H1 candles 01:00-08:00 server: highest high / lowest low)
        root.addView(text("ពី MT5 របស់អ្នក (ត្រឹមត្រូវជាង): Range = ទៀន H1 ម៉ោង 01:00–08:00 server "
                + "(High ខ្ពស់បំផុត / Low ទាបបំផុត) · ATR D1 = indicator ATR(14) លើក្រាប់ D1 "
                + "អានលើទៀនថ្ងៃមុន (ថ្ងៃដែលបិទរួច)", 12, MUTED, false));
        LinearLayout mRow = new LinearLayout(this);
        mRow.setGravity(android.view.Gravity.CENTER_VERTICAL);
        root.addView(mRow);
        eHi = new EditText(this);
        eLo = new EditText(this);
        eAtr = new EditText(this);
        for (EditText e : new EditText[]{eHi, eLo, eAtr}) {
            e.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_DECIMAL);
            e.setTextColor(Color.WHITE);
            e.setTextSize(16);
            e.setSingleLine(true);
            e.setHintTextColor(Color.parseColor("#666666"));
        }
        eHi.setHint("Range High");
        eLo.setHint("Range Low");
        eAtr.setHint("ATR D1 (MT5)");
        mRow.addView(eHi, new LinearLayout.LayoutParams(0, -2, 1));
        mRow.addView(eLo, new LinearLayout.LayoutParams(0, -2, 1));
        mRow.addView(eAtr, new LinearLayout.LayoutParams(0, -2, 1));
        Button bCalc = button("គណនា", GOLD, Color.BLACK);
        bCalc.setTextSize(13);
        bCalc.setOnClickListener(v -> {
            try {
                long hiC = SessionBreakout.cents(Double.parseDouble(eHi.getText().toString().trim()));
                long loC = SessionBreakout.cents(Double.parseDouble(eLo.getText().toString().trim()));
                if (hiC <= loC) throw new IllegalArgumentException();
                long nowS = SessionBreakout.toServer(System.currentTimeMillis());
                java.text.SimpleDateFormat df = new java.text.SimpleDateFormat("yyyy-MM-dd", Locale.US);
                df.setTimeZone(java.util.TimeZone.getTimeZone("UTC"));
                String at = eAtr.getText().toString().trim();
                double atr = at.isEmpty() ? Double.NaN : Double.parseDouble(at);
                SharedPreferences.Editor me = SignalService.prefs(this).edit()
                        .putString("sb_mdate", df.format(new java.util.Date(nowS)))
                        .putLong("sb_mhi", hiC).putLong("sb_mlo", loC).putLong("sb_ms", 0)
                        .putString("sb_notified", "");
                boolean fromApp = at.equals(filledAtr);    // unchanged 📥 PAXG estimate is not an MT5 value
                if (!Double.isNaN(atr) && atr > 0 && !fromApp)
                    me.putFloat("sb_matr", (float) atr).putString("sb_matr_day", df.format(new java.util.Date(nowS)));
                else me.remove("sb_matr").remove("sb_matr_day");
                if (fromApp) atr = Double.NaN;
                me.apply();
                SessionBreakout.Levels l = SessionBreakout.levels(hiC, loC);
                double ratio = !Double.isNaN(atr) && atr > 0 ? l.widthC / 100.0 / atr : Double.NaN;
                String atrLine = Double.isNaN(ratio) ? "ATR unverified – enter MT5 ATR"
                        : String.format(Locale.US, "WIDTH / ATR = %.3f (ត្រូវនៅចន្លោះ 0.150 – 0.700) %s", ratio,
                            ratio < 0.15 ? "→ range_too_narrow" : ratio > 0.70 ? "→ range_too_wide" : "✔");
                new android.app.AlertDialog.Builder(this).setTitle("6 Session v3 · ថ្ងៃនេះ")
                        .setMessage("Width " + SessionBreakout.p(l.widthC) + "\n" + atrLine + "\n\n"
                                + "BUY STOP " + SessionBreakout.p(l.buyE) + "\nSL " + SessionBreakout.p(l.buySL)
                                + "\nTP " + SessionBreakout.p(l.buyTP) + "\n\nSELL STOP " + SessionBreakout.p(l.sellE)
                                + "\nSL " + SessionBreakout.p(l.sellSL) + "\nTP " + SessionBreakout.p(l.sellTP)
                                + "\n\nApp នឹងពិនិត្យ filter ATR / spread និងចំហៀងដែលបំបែករួច ក្នុង ១ នាទី")
                        .setPositiveButton("OK", null).show();
                new Thread(() -> {
                    SignalService.sessionBreakout(getApplicationContext());
                    ui.post(this::render);
                }).start();
            } catch (Exception ex) {
                Toast.makeText(this, "វាយ High និង Low ឱ្យត្រូវ (High > Low)", Toast.LENGTH_LONG).show();
            }
        });
        mRow.addView(bCalc, new LinearLayout.LayoutParams(dp(90), dp(48)));
        // fill the three boxes with the app's own estimates (PAXG + spot gap), then check them in MT5
        Button bFill = button("📥 យកលេខប្រហាក់ប្រហែលពី app (ពិនិត្យជាមួយ MT5 សិន)", Color.parseColor("#2A2A2A"), GOLD);
        bFill.setTextSize(12);
        bFill.setOnClickListener(v -> {
            SharedPreferences sp = SignalService.prefs(this);
            if (sp.getInt("sb_cnt", 0) > 0) {
                eHi.setText(SessionBreakout.p(sp.getLong("sb_hi", 0)));
                eLo.setText(SessionBreakout.p(sp.getLong("sb_lo", 0)));
            }
            float pa = sp.getFloat("sb_paxgatr", -1);
            if (pa > 0) {
                filledAtr = String.format(Locale.US, "%.2f", pa);
                eAtr.setText(filledAtr);
            }
            Toast.makeText(this, "នេះជាលេខប្រហាក់ប្រហែល · កែឱ្យដូច MT5 រួចចុច «គណនា»", Toast.LENGTH_LONG).show();
        });
        root.addView(bFill, new LinearLayout.LayoutParams(-1, dp(46)));

        LinearLayout sbRow = new LinearLayout(this);
        root.addView(sbRow);
        sbRow.addView(field("Spread XAUUSD $", "sb_spread", 0.40f), new LinearLayout.LayoutParams(0, -2, 1));
        Button bSbTest = button("ពិនិត្យ Section 7", Color.parseColor("#2A2A2A"), GOLD);
        bSbTest.setTextSize(12);
        bSbTest.setOnClickListener(v -> new android.app.AlertDialog.Builder(this)
                .setTitle("Section 7 self-test (លេខតេស្តថេរ មិនមែនសញ្ញាថ្ងៃនេះ)")
                .setMessage(SessionBreakout.selfTest() + "\n\nDaily range estimate test:\n" + RangeEstimate.selfTest()
                        + "\n\nPivot test (2026-12-23):\n" + Pivots.selfTest())
                .setPositiveButton("OK", null).show());
        sbRow.addView(bSbTest, new LinearLayout.LayoutParams(0, dp(48), 1));
        root.addView(text("Signals are generated by fixed rules and are for education and demo testing only. "
                + "They are not financial advice. Trading gold carries a high risk of loss.", 11, MUTED, false));
        root.addView(text("V3 M5: XAUUSD · 14:00–23:00 · 3 Supertrend H1 · 5 MA20 កាត់ MA50 លើ M15 · "
                + "រោទ៍តែពេល H1 និង H4 ស្រប · TP 1:2", 11, MUTED, false));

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

        LinearLayout aRow = new LinearLayout(this);
        LinearLayout.LayoutParams lar = new LinearLayout.LayoutParams(-1, dp(52));
        lar.topMargin = dp(10);
        root.addView(aRow, lar);
        bSound = button("", Color.parseColor("#2A2A2A"), Color.WHITE);
        bSound.setTextSize(14);
        bSound.setOnClickListener(v -> {
            SharedPreferences sp = SignalService.prefs(this);
            sp.edit().putBoolean("sound_on", !sp.getBoolean("sound_on", true)).apply();
            render();
        });
        aRow.addView(bSound, new LinearLayout.LayoutParams(0, -1, 1));
        bVib = button("", Color.parseColor("#2A2A2A"), Color.WHITE);
        bVib.setTextSize(14);
        bVib.setOnClickListener(v -> {
            SharedPreferences sp = SignalService.prefs(this);
            sp.edit().putBoolean("vib_on", !sp.getBoolean("vib_on", true)).apply();
            render();
        });
        LinearLayout.LayoutParams lvb = new LinearLayout.LayoutParams(0, -1, 1);
        lvb.leftMargin = dp(8);
        aRow.addView(bVib, lvb);

        // volume slider + test
        LinearLayout vRow = new LinearLayout(this);
        vRow.setGravity(android.view.Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams lvr = new LinearLayout.LayoutParams(-1, dp(52));
        lvr.topMargin = dp(6);
        root.addView(vRow, lvr);
        tVol = text("", 14, Color.WHITE, false);
        vRow.addView(tVol, new LinearLayout.LayoutParams(dp(96), -2));
        android.widget.SeekBar sb = new android.widget.SeekBar(this);
        sb.setMax(100);
        sb.setProgress(SignalService.prefs(this).getInt("vol", 80));
        sb.setOnSeekBarChangeListener(new android.widget.SeekBar.OnSeekBarChangeListener() {
            public void onProgressChanged(android.widget.SeekBar s, int v, boolean u) {
                if (!u) return;
                SignalService.prefs(MainActivity.this).edit().putInt("vol", Math.max(5, v)).apply();
                tVol.setText("កម្រិតសំឡេង " + Math.max(5, v) + "%");
            }
            public void onStartTrackingTouch(android.widget.SeekBar s) {}
            public void onStopTrackingTouch(android.widget.SeekBar s) {
                SignalService.alert(getApplicationContext());
            }
        });
        vRow.addView(sb, new LinearLayout.LayoutParams(0, -2, 1));
        Button bTest = button("សាកល្បង", Color.parseColor("#1F1F1F"), MUTED);
        bTest.setTextSize(13);
        bTest.setOnClickListener(v -> SignalService.alert(getApplicationContext()));
        vRow.addView(bTest, new LinearLayout.LayoutParams(dp(92), -1));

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
                "តម្លៃមកពី Binance (XAUUSD, EURUSD) និង Yahoo Finance (គូរូបិយប័ណ្ណផ្សេងទៀត និង XAGUSD)។ "
                        + "តម្លៃ XAGUSD យឺតប្រហែល 10 នាទី។ តម្លៃអាចខុសពី broker បន្តិច។ "
                        + "ទំហំកិច្ចសន្យា (contract size) ខុសគ្នាតាម broker · ពិនិត្យក្នុង MT5 › Specification។ "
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
        SharedPreferences sp0 = SignalService.prefs(this);
        sp0.edit().putString("sym", Syms.valid(sp0.getString("sym", "XAUUSD"))).apply();
        Syms.audusd = sp0.getFloat("px_AUDUSD", 0.65f);
        SignalService.ensureRunning(getApplicationContext());
        ui.post(refresher);
    }

    @Override
    protected void onPause() {
        ui.removeCallbacks(refresher);
        super.onPause();
    }

    /** Pivot section text: neutral grey, ordered by price, no direction words. */
    static String pvText(SharedPreferences p) {
        SignalService.resetStaleManual(p);
        boolean manual = p.contains("pv_mh") && p.contains("pv_ml") && p.contains("pv_mc");
        double h, l, c;
        if (manual) {
            h = p.getFloat("pv_mh", 0); l = p.getFloat("pv_ml", 0); c = p.getFloat("pv_mc", 0);
        } else {
            h = p.getFloat("pv_h", -1); l = p.getFloat("pv_l", -1); c = p.getFloat("pv_c", -1);
        }
        if (h <= 0 || l <= 0 || c <= 0) return "កំពុងទាញទិន្នន័យ… / Loading…";
        Pivots v = Pivots.compute(h, l, c);
        StringBuilder sb = new StringBuilder();
        sb.append(manual ? "(MT5)" : "(PAXG approximate)")
                .append(String.format(Locale.US, "  H %.2f · L %.2f · C %.2f\n", h, l, c));
        sb.append("R2 / Resistance 2:   ").append(Pivots.f(v.r2)).append("\n");
        sb.append("R1 / Resistance 1:   ").append(Pivots.f(v.r1)).append("\n");
        sb.append("P  / Pivot:               ").append(Pivots.f(v.p)).append("\n");
        sb.append("S1 / Support 1:        ").append(Pivots.f(v.s1)).append("\n");
        sb.append("S2 / Support 2:        ").append(Pivots.f(v.s2));
        double price = p.contains("re_mprice") ? p.getFloat("re_mprice", 0) : p.getFloat("re_px", -1);
        if (price > 0) sb.append(String.format(Locale.US, "\n\nPRICE %.2f · ", price)).append(v.position(price));
        return sb.toString();
    }

    /** Daily range estimate card text. Neutral wording only: no direction, no arrows. */
    static String reText(SharedPreferences p) {
        // PRICE: manual MT5 price if filled, else the feed (approximate)
        double price;
        String pxSrc;
        if (p.contains("re_mprice")) {
            price = p.getFloat("re_mprice", 0);
            pxSrc = "MT5";
        } else {
            price = p.getFloat("re_px", -1);
            pxSrc = "approximate, " + p.getString("re_src", "PAXG");
        }
        // ATR: MT5 value entered for v3 today, else PAXG ATR (approximate)
        String[] al = new String[1];
        double atr = SignalService.sharedAtr(p, al);
        String atrSrc = al[0];
        if (price <= 0 || atr <= 0) return "កំពុងទាញទិន្នន័យ… / Loading…";
        double hi = p.getFloat("re_hi", -1), lo = p.getFloat("re_lo", -1);
        RangeEstimate r = RangeEstimate.compute(price, atr, hi, lo);
        StringBuilder sb = new StringBuilder();
        sb.append(String.format(Locale.US, "PRICE %.2f (%s) · ATR D1 %.2f (%s)\n\n", price, pxSrc, atr, atrSrc));
        sb.append("ថ្ងៃធម្មតា / Normal day:   ").append(r.normalLo).append(" – ").append(r.normalHi).append(" $/oz\n");
        sb.append("ថ្ងៃរត់ខ្លាំង / Strong day:   ").append(r.strongLo).append(" – ").append(r.strongHi).append(" $/oz\n");
        if (r.usedPct >= 0) {
            sb.append(String.format(Locale.US, "\nRange used today: %d%% of ATR (High %.0f · Low %.0f)\n", r.usedPct, hi, lo));
            sb.append("Typical room left: $").append(r.roomLeft);
            if (r.movedMore)
                sb.append("\nថ្ងៃនេះរេលើសថ្ងៃធម្មតារួចហើយ / Today has already moved more than a normal day");
        }
        if (RangeEstimate.holiday(System.currentTimeMillis()))
            sb.append("\n\nHoliday: thin market, ranges are often smaller and spreads wider.");
        return sb.toString();
    }

    /** First line: when XAUUSD data was last updated; red warning if stale (>5 min), failing, or monitoring stopped. */
    static CharSequence withFresh(SharedPreferences p, String body) {
        long now = System.currentTimeMillis();
        long ok = p.getLong("data_ok_ms", 0);
        String err = p.getString("data_err", "");
        java.text.SimpleDateFormat hm = new java.text.SimpleDateFormat("HH:mm", Locale.US);
        String line;
        boolean bad;
        if (ok == 0) {
            line = "⚠ មិនទាន់មានទិន្នន័យ · ចុច «ចាប់ផ្តើមតាមដាន» ខាងលើ";
            bad = true;
        } else {
            long min = (now - ok) / 60_000;
            bad = min >= 5 || !err.isEmpty();
            if (!bad) line = "✓ ធ្វើបច្ចុប្បន្នភាពចុងក្រោយ " + hm.format(new java.util.Date(ok));
            else {
                String ago = min < 60 ? min + " នាទី" : min < 1440 ? (min / 60) + " ម៉ោង" : (min / 1440) + " ថ្ងៃ";
                line = "⚠ ទិន្នន័យចាស់ · ចុងក្រោយ " + hm.format(new java.util.Date(ok)) + " (" + ago + "មុន) · លេខខាងក្រោមមិនមែនជាលេខបច្ចុប្បន្នទេ";
                if (!err.isEmpty()) line += "\n⚠ ទាញទិន្នន័យមិនបាន (" + err + " · " + hm.format(new java.util.Date(p.getLong("data_err_ms", now))) + ") · ពិនិត្យ internet";
                else if (!SignalService.alive) line += "\n⚠ ការតាមដានបានឈប់ · ចុច «ចាប់ផ្តើមតាមដាន» ខាងលើ";
            }
        }
        android.text.SpannableStringBuilder sb = new android.text.SpannableStringBuilder(line);
        sb.setSpan(new android.text.style.ForegroundColorSpan(bad ? Color.rgb(0xFF, 0x52, 0x52) : Color.rgb(0x66, 0xBB, 0x6A)),
                0, line.length(), 0);
        sb.append("\n").append(body);
        return sb;
    }

    static String sbText(SharedPreferences p) {
        if (!p.getBoolean("f_sb", true)) return "បិទ";
        String st = p.getString("sb_state", "");
        if (st.isEmpty()) return "កំពុងគណនា…" + (p.getString("sb_err", "").isEmpty() ? "" : " (" + p.getString("sb_err", "") + ")");
        boolean dst = SessionBreakout.usDst(System.currentTimeMillis());
        StringBuilder sb = new StringBuilder();
        sb.append("ថ្ងៃ server ").append(p.getString("sb_date", "")).append(" · ").append(st).append("\n")
                .append(SessionBreakout.stateKh(st));
        if ("SKIPPED".equals(st)) sb.append(" · ").append(SessionBreakout.reasonKh(p.getString("sb_reason", "")));
        if (p.getInt("sb_cnt", 0) > 0)
            sb.append("\nRange ").append(SessionBreakout.p(p.getLong("sb_hi", 0))).append(" – ")
                    .append(SessionBreakout.p(p.getLong("sb_lo", 0))).append(" (").append(p.getInt("sb_cnt", 0)).append(" ទៀន M5)");
        String[] al = new String[1];
        double atr = SignalService.sharedAtr(p, al);
        if (atr > 0) sb.append(String.format(Locale.US, "\nATR D1 %.2f (%s)", atr, al[0]));
        float ratio = p.getFloat("sb_ratio", -1);
        if (ratio > 0) sb.append(String.format(Locale.US, " · WIDTH/ATR = %.3f (0.150–0.700)", ratio));
        if (p.getBoolean("sb_atrunv", false)) sb.append("\n⚠ ATR unverified – enter MT5 ATR");
        if (SessionBreakout.approx(st)) sb.append("\n⚠ approximate: ស្ថានភាពនេះគណនាពីតម្លៃ PAXG មិនមែនពី MT5 · ពិនិត្យក្នុង MT5");
        String orders = SignalService.sbOrders(p);
        if (!orders.isEmpty() && !"WAITING_RANGE".equals(st) && !"SKIPPED".equals(st)) sb.append("\n").append(orders);
        if (!p.getString("sb_trig", "").isEmpty()) sb.append("\nចូលនៅ ").append(p.getString("sb_trig", "")).append(" server");
        if (st.startsWith("CLOSED"))
            sb.append(String.format(Locale.US, "\nបិទនៅ %s server · ប្រហែល %+.2f $ (0.01 lot)",
                    p.getString("sb_closeT", ""), p.getFloat("sb_result", 0)));
        sb.append("\nម៉ោងកម្ពុជា: range ").append(dst ? "05:00–13:00" : "06:00–14:00")
                .append(" · order ").append(dst ? "13:00" : "14:00")
                .append(" · លុបបើមិនចូល ").append(dst ? "19:00" : "20:00")
                .append(" · បិទ ").append(dst ? "02:00" : "03:00").append(" ព្រឹក");
        sb.append("\nតម្លៃ: ").append(p.getString("sb_src", "")).append(" (ប្រហាក់ប្រហែល MT5)");
        return sb.toString();
    }

    /** "BUY", "SELL", "5 SELL" … for a symbol right now (V3 or any formula), "" if none. */
    static String sigText(SharedPreferences p, String sym) {
        String sc = p.getString("scan_" + sym, "");
        if (p.getBoolean("f_v3", true) && (sc.endsWith("BUY") || sc.endsWith("SELL")))   // V3 M5
            return sc.endsWith("BUY") ? "BUY" : "SELL";
        long now = System.currentTimeMillis();
        for (int i = 0; i < Formulas.IDS.length; i++) {
            String id = Formulas.IDS[i], k = sym + "_" + id;
            if (!Formulas.on(p, id) || p.getLong("fexp_" + k, 0) <= now) continue;
            int s = p.getInt("fsig_" + k, 0);
            if (s != 0) return (i + 1) + " " + (s > 0 ? "BUY" : "SELL");
        }
        return "";
    }

    /** A small labelled number box that saves to prefs as you type. */
    private LinearLayout field(String label, String key, float def) {
        SharedPreferences p = SignalService.prefs(this);
        LinearLayout f = new LinearLayout(this);
        f.setOrientation(LinearLayout.VERTICAL);
        f.setPadding(0, 0, dp(8), 0);
        f.addView(text(label, 12, MUTED, false));
        EditText e = new EditText(this);
        e.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_DECIMAL);
        e.setTextColor(Color.WHITE);
        e.setTextSize(18);
        e.setSingleLine(true);
        e.setText(Lot.num(p.getFloat(key, def)));
        e.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence c, int a, int b, int d) {}
            public void onTextChanged(CharSequence c, int a, int b, int d) {}
            public void afterTextChanged(Editable ed) {
                try {
                    float v = Float.parseFloat(ed.toString().trim());
                    if (v > 0) {
                        p.edit().putFloat(key, v).apply();
                        render();
                    }
                } catch (Exception ignored) {
                }
            }
        });
        f.addView(e);
        return f;
    }

    private void toggle() {
        boolean running = SignalService.alive;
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
        boolean running = SignalService.alive;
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
        boolean running = SignalService.alive;
        bOverlay.setText(running && p.getBoolean("ov_on", true)
                ? "លាក់ផ្ទាំងអណ្តែត"
                : "បង្ហាញផ្ទាំងអណ្តែតលើ MT5");
        bUsage.setText(Overlay.usageGranted(this)
                ? "✓ ផ្ទាំងអណ្តែតបង្ហាញតែលើ MT5"
                : "អនុញ្ញាតឱ្យផ្ទាំងលាក់ពេលចេញពី MT5");
        bSym.setText("សញ្ញាសម្រាប់: " + p.getString("sym", "XAUUSD") + " · ចុចដើម្បីប្តូរ");
        bLotMode.setText(p.getBoolean("fixed_lot", true)
                ? "Lot: ថេរ 0.01 រហូត · ចុចដើម្បីគណនាតាម %"
                : "Lot: គណនាតាមប្រថុយ % · ចុចដើម្បីប្រើ 0.01 ថេរ");
        boolean so = p.getBoolean("sound_on", true), vi = p.getBoolean("vib_on", true);
        bSound.setText(so ? "🔔 សំឡេង: បើក" : "🔕 សំឡេង: បិទ");
        bSound.setTextColor(so ? GREEN : MUTED);
        bVib.setText(vi ? "📳 ញ័រ: បើក" : "📴 ញ័រ: បិទ");
        bVib.setTextColor(vi ? GREEN : MUTED);
        tVol.setText("កម្រិតសំឡេង " + p.getInt("vol", 80) + "%");
        bStart.setText(running ? "បិទការតាមដាន" : "ចាប់ផ្តើមតាមដាន (ជូនដំណឹង)");

        String err = p.getString("error", "");
        String checked = p.getString("checked", "");
        boolean open = p.getBoolean("open", true);
        StringBuilder st = new StringBuilder(running ? "● កំពុងតាមដាន" : "○ មិនទាន់តាមដាន");
        if (!checked.isEmpty()) st.append(" · ពិនិត្យចុងក្រោយ ").append(checked);
        if (!open) st.append("\nទីផ្សារបិទ (ចុងសប្តាហ៍) · គ្មានការជូនដំណឹង");
        if (!err.isEmpty()) st.append("\n").append(err);
        tStatus.setText(st.toString());
        tStatus.setTextColor(err.isEmpty() ? MUTED : RED);

        int sg = p.getInt("signal", 0);
        lotBox.setVisibility(checked.isEmpty() || sg == 0 ? View.GONE : View.VISIBLE);
        if (!checked.isEmpty() && sg != 0) {
            Lot lot = Lot.from(p, p.getString("rsym", p.getString("sym", "XAUUSD")));
            GradientDrawable chip = new GradientDrawable();
            chip.setColor(sg > 0 ? GREEN : RED);
            tDir.setBackground(chip);
            tDir.setText(sg > 0 ? "BUY" : "SELL");
            tLot.setText(lot.lotText());
            tLotNote.setText(lot.note());
            tLotNote.setTextColor(lot.warn() ? RED : MUTED);
            String[][] rows = lot.rows();
            for (int i = 0; i < 6; i++) {
                cellL[i].setText(rows[i][0]);
                cellV[i].setText(rows[i][1]);
                cellV[i].setTextColor(i == 2 ? RED : i == 3 ? GREEN : Color.WHITE);
            }
            String ls = p.getString("rsym", p.getString("sym", "XAUUSD"));
            double[] pv = Strategy.prices(p, ls, sg);
            if (pv != null) {
                cellL[0].setText("TP · " + rows[0][1]);
                cellV[0].setText(Strategy.fmtPrice(ls, pv[2]));
                cellV[0].setTextColor(GREEN);
                cellL[1].setText("SL · " + rows[1][1]);
                cellV[1].setText(Strategy.fmtPrice(ls, pv[1]));
                cellV[1].setTextColor(RED);
            }
        }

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
            String lv = Strategy.levels(p, rs, sig);
            tLevels.setText((lv != null ? lv + "\n" : "") + String.format(Locale.US,
                    "SL ចម្ងាយ %s · TP ចម្ងាយ %s\nវាស់ពីតម្លៃចូលពិតក្នុង MT5 · ខាតបើប៉ះ SL ≈ $%.2f នៅ 0.01 lot",
                    Strategy.dist(rs, p.getFloat("sld", 0)), Strategy.dist(rs, p.getFloat("tpd", 0)),
                    Strategy.money001(rs, p.getFloat("sld", 0), price)));
        } else {
            String bl = p.getString("blocked", "");
            tLevels.setText(!bl.isEmpty() ? bl : "គ្មានសញ្ញាលើទៀន M5 ដែលទើបបិទ");
        }
        String[] wn = Syms.names();
        String shown = p.getString("sym", "XAUUSD");
        for (int i = 0; i < wn.length; i++) {
            boolean on = Syms.watched(p, wn[i]) || wn[i].equals(shown);
            String sc = p.getString("scan_" + wn[i], "");
            String wsg = sigText(p, wn[i]);
            String line = sc.length() >= 5 ? sc.substring(0, 5) + " " + (wsg.isEmpty() ? "—" : wsg) : wsg;
            watchBtns[i].setText((on ? "✓ " : "") + wn[i] + (on && !line.isEmpty() ? "\n" + line : ""));
            watchBtns[i].setTextColor(on ? (wsg.contains("BUY") ? GREEN : wsg.contains("SELL") ? RED : Color.WHITE) : MUTED);
            watchBtns[i].setBackgroundColor(Color.parseColor(on ? "#2A2A2A" : "#161616"));
        }
        String[] fids = {"v3", "f3", "f5", "sb"};
        String[] flab = {"V3 M5 XAU", "3 Supertrend H1", "5 MA 20/50 M15", "6 Session v3"};
        for (int i = 0; i < fids.length; i++) {
            boolean on = Formulas.on(p, fids[i]);
            fBtns[i].setText((on ? "✓ " : "") + flab[i]);
            fBtns[i].setTextColor(on ? GOLD : MUTED);
            fBtns[i].setBackgroundColor(Color.parseColor(on ? "#2A2A2A" : "#161616"));
        }
        String ftf = p.getString("ftf", "1h");
        float tpm = SignalService.prefs(this).getFloat("f5_tp", 1.5f);
        bTf.setText("TP រូបមន្ត 5: " + (tpm == 1f ? "1" : tpm == 2f ? "2" : "1.5") + "×SL ("
                + (tpm == 1f ? "ឈ្នះ ~60%" : tpm == 2f ? "ឈ្នះ ~44%" : "ឈ្នះ ~50%") + ") · ចុចដើម្បីប្តូរ 1× → 1.5× → 2×");
        StringBuilder fsb = new StringBuilder();
        for (String fsym : Formulas.SYMS) {
            if (!Syms.watched(p, fsym)) continue;
            String fl = SignalService.formulaLine(p, fsym);
            if (!fl.isEmpty()) fsb.append(fsym).append(":  ").append(fl).append("\n");
        }
        tForm.setText(fsb.toString().trim());
        tSB.setText(withFresh(p, sbText(p)));
        tRE.setText(withFresh(p, reText(p)));
        tPV.setText(pvText(p));
        if (p.getInt("sb_cnt", 0) > 0) {
            eHi.setHint("High ≈" + SessionBreakout.p(p.getLong("sb_hi", 0)));
            eLo.setHint("Low ≈" + SessionBreakout.p(p.getLong("sb_lo", 0)));
        }
        float paH = p.getFloat("sb_paxgatr", -1);
        if (paH > 0) eAtr.setHint(String.format(Locale.US, "ATR ≈%.2f", paH));
        boolean pinOn = p.getBoolean("pin_on", true);
        bPin.setText((pinOn ? "✓ " : "") + "🕯 រោទ៍ទៀនច្រានចោល (pin bar) M15 / H1: " + (pinOn ? "បើក" : "បិទ"));
        bPin.setTextColor(pinOn ? GOLD : MUTED);
        boolean hlOn = p.getBoolean("hl_on", true);
        bHL.setText((hlOn ? "✓ " : "") + "⏰ XAUUSD ជិត High / Low ថ្ងៃនេះ (±$2) រោទ៍ 15 វិនាទី: " + (hlOn ? "បើក" : "បិទ"));
        bHL.setTextColor(hlOn ? GOLD : MUTED);
        boolean mmOn = p.getBoolean("mm_on", true);
        float mmMid = p.getFloat("mm_mid", 0);
        bMM.setText((mmOn ? "✓ " : "") + "📐 XAUUSD ប៉ះកណ្តាល MA20 / MA50 (M15) រោទ៍ 15 វិនាទី: " + (mmOn ? "បើក" : "បិទ")
                + (mmOn && mmMid > 0 ? String.format(Locale.US, "\nកណ្តាលឥឡូវ ≈ %.2f", mmMid) : ""));
        bMM.setTextColor(mmOn ? GOLD : MUTED);
        boolean jOn = p.getBoolean("jump_mt5", true);
        bJump.setText((jOn ? "✓ " : "") + "📲 មានសញ្ញា BUY / SELL → បើក MT5 ពីលើ app ផ្សេងភ្លាម: " + (jOn ? "បើក" : "បិទ"));
        bJump.setTextColor(jOn ? GOLD : MUTED);
        String lvSym = p.getString("sym", "XAUUSD");
        tLvTitle.setText("🔔 រោទ៍ 5 វិនាទី ពេលតម្លៃ " + lvSym + ("XAUUSD".equals(lvSym) ? " ជិតកម្រិត ±$2" : " ប៉ះកម្រិត") + " (វាយច្រើនបាន ដោយក្បៀស · ទុកទទេ = លុប)");
        StringBuilder lsb = new StringBuilder();
        for (String ls : Syms.names()) {
            String lvs = p.getString("lv_" + ls, "");
            if (!lvs.isEmpty()) lsb.append(ls).append(": ").append(lvs).append("\n");
        }
        for (String ls : Syms.names()) {
            String pl = p.getString("pinLast_" + ls, "");
            if (!pl.isEmpty()) lsb.append("🕯 ").append(ls).append(" ").append(pl).append("\n");
        }
        tLv.setText(lsb.length() == 0 ? "មិនទាន់មានកម្រិតរោទ៍" : lsb.toString().trim());
        String csym = p.getString("sym", "XAUUSD");
        tCal.setText(p.contains("off_" + csym)
                ? String.format(Locale.US, "%s: កែតម្រូវរួច (ខុសគ្នា %s) · កែម្តងទៀតរៀងរាល់ថ្ងៃ", csym,
                    Strategy.fmtPrice(csym, p.getFloat("off_" + csym, 0)))
                : csym + ": មិនទាន់កែតម្រូវ · វាយតម្លៃ SELL ក្នុង MT5 រួចចុច «កែតម្រូវ»");

        tPrice.setText(String.format(Locale.US, "%s ≈ %s (អាចខុសពីតម្លៃ MT5)",
                Strategy.pairFor(rs), Strategy.fmtPrice(rs, price)));

        int trend = p.getInt("trend", 0);
        String tr = trend > 0 ? "ឡើង ▲" : trend < 0 ? "ចុះ ▼" : "អព្យាក្រឹត (ADX ទាប ឬគ្មានទិស)";
        tStats.setText(String.format(Locale.US,
                "និន្នាការ M15: %s\nADX: %.1f (ត្រូវ ≥ 16)\nRSI M5: %.1f\nEMA5 %s · EMA13 %s\nATR M5: %s",
                tr, p.getFloat("adx", 0), p.getFloat("rsi", 0),
                Strategy.fmtPrice(rs, p.getFloat("fast", 0)), Strategy.fmtPrice(rs, p.getFloat("slow", 0)),
                Strategy.dist(rs, p.getFloat("atr", 0))));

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
