package com.chetra.goldsignal.control;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONObject;

import java.security.SecureRandom;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;

/** Gold Signal Control: make, pause, resume, free and delete activation codes. */
public class MainActivity extends Activity {
    static final int BG = Color.parseColor("#111111"), CARD = Color.parseColor("#1E1E1E"),
            GOLD = Color.parseColor("#F2B807"), GREEN = Color.parseColor("#4CAF50"),
            RED = Color.parseColor("#FF5252"), MUTED = Color.parseColor("#9E9E9E");
    private LinearLayout list;
    private TextView status;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        if (Fb.signedIn(this)) showMain(); else showLogin();
    }

    private int dp(int v) { return (int) (v * getResources().getDisplayMetrics().density); }

    private TextView text(String s, int size, int color, boolean bold) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(size);
        t.setTextColor(color);
        if (bold) t.setTypeface(null, android.graphics.Typeface.BOLD);
        return t;
    }

    private Button button(String s, int bg, int fg) {
        Button bt = new Button(this);
        bt.setText(s);
        bt.setAllCaps(false);
        bt.setTextColor(fg);
        GradientDrawable g = new GradientDrawable();
        g.setColor(bg);
        g.setCornerRadius(dp(8));
        bt.setBackground(g);
        return bt;
    }

    private LinearLayout page() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(BG);
        root.setPadding(dp(18), dp(30), dp(18), dp(18));
        return root;
    }

    // ---------------- login ----------------

    private void showLogin() {
        LinearLayout root = page();
        root.addView(text("Gold Signal Control", 26, GOLD, true));
        TextView hint = text("ពាក្យសម្ងាត់ admin (យ៉ាងតិច 6 តួ)", 15, Color.WHITE, false);
        hint.setPadding(0, dp(24), 0, dp(8));
        root.addView(hint);
        EditText pw = new EditText(this);
        pw.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        pw.setTextColor(Color.WHITE);
        root.addView(pw, new LinearLayout.LayoutParams(-1, -2));
        Button in = button("ចូល", GOLD, Color.BLACK);
        Button create = button("បង្កើតគណនី admin (លើកដំបូងតែម្តង)", CARD, Color.WHITE);
        LinearLayout.LayoutParams l1 = new LinearLayout.LayoutParams(-1, dp(52));
        l1.topMargin = dp(14);
        root.addView(in, l1);
        LinearLayout.LayoutParams l2 = new LinearLayout.LayoutParams(-1, dp(52));
        l2.topMargin = dp(10);
        root.addView(create, l2);
        TextView msg = text("", 14, RED, false);
        msg.setPadding(0, dp(16), 0, 0);
        root.addView(msg);
        View.OnClickListener go = v -> {
            boolean mk = v == create;
            String p = pw.getText().toString();
            msg.setTextColor(MUTED);
            msg.setText("កំពុងភ្ជាប់…");
            new Thread(() -> {
                String err = Fb.signIn(this, p, mk);
                runOnUiThread(() -> {
                    if (err == null) showMain();
                    else { msg.setTextColor(RED); msg.setText(err); }
                });
            }).start();
        };
        in.setOnClickListener(go);
        create.setOnClickListener(go);
        setContentView(root);
    }

    // ---------------- codes ----------------

    private void showMain() {
        ScrollView sc = new ScrollView(this);
        sc.setBackgroundColor(BG);
        LinearLayout root = page();
        sc.addView(root);

        LinearLayout top = new LinearLayout(this);
        top.setGravity(Gravity.CENTER_VERTICAL);
        TextView t = text("Gold Signal Control", 22, GOLD, true);
        top.addView(t, new LinearLayout.LayoutParams(0, -2, 1));
        Button out = button("ចេញ", CARD, MUTED);
        out.setOnClickListener(v -> { Fb.signOut(this); showLogin(); });
        top.addView(out, new LinearLayout.LayoutParams(dp(72), dp(40)));
        root.addView(top);

        TextView nl = text("ឈ្មោះ / ចំណាំ សម្រាប់កូដថ្មី (ឧ. ឈ្មោះមិត្ត)", 14, Color.WHITE, false);
        nl.setPadding(0, dp(18), 0, dp(4));
        root.addView(nl);
        EditText note = new EditText(this);
        note.setTextColor(Color.WHITE);
        note.setSingleLine(true);
        root.addView(note, new LinearLayout.LayoutParams(-1, -2));
        Button add = button("➕ បង្កើតកូដថ្មី", GOLD, Color.BLACK);
        LinearLayout.LayoutParams la = new LinearLayout.LayoutParams(-1, dp(52));
        la.topMargin = dp(8);
        root.addView(add, la);
        add.setOnClickListener(v -> newCode(note.getText().toString().trim(), note));

        LinearLayout bar = new LinearLayout(this);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setPadding(0, dp(20), 0, dp(6));
        status = text("", 14, MUTED, false);
        bar.addView(status, new LinearLayout.LayoutParams(0, -2, 1));
        Button rf = button("🔄", CARD, Color.WHITE);
        rf.setOnClickListener(v -> load());
        bar.addView(rf, new LinearLayout.LayoutParams(dp(56), dp(40)));
        root.addView(bar);

        list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        root.addView(list);
        setContentView(sc);
        load();
    }

    private static final String ALPHA = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789";

    private void newCode(String note, EditText field) {
        SecureRandom r = new SecureRandom();
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < 8; i++) sb.append(ALPHA.charAt(r.nextInt(ALPHA.length())));
        String code = sb.toString();
        new Thread(() -> {
            try {
                JSONObject o = new JSONObject().put("active", true).put("note", note)
                        .put("created", new JSONObject().put(".sv", "timestamp"));
                Fb.db(this, "PUT", "/codes/" + code, o.toString());
                runOnUiThread(() -> {
                    field.setText("");
                    copy(code);
                    new AlertDialog.Builder(this).setTitle("កូដថ្មី").setMessage(code + "\n\n(បាន copy រួចហើយ · ផ្ញើឱ្យមិត្តរបស់អ្នក)")
                            .setPositiveButton("OK", null).show();
                    load();
                });
            } catch (Exception e) { err(e); }
        }).start();
    }

    private void load() {
        status.setText("កំពុងទាញ…");
        new Thread(() -> {
            try {
                String body = Fb.db(this, "GET", "/codes", null);
                List<String[]> rows = new ArrayList<>();
                List<JSONObject> objs = new ArrayList<>();
                if (body != null && !body.trim().equals("null")) {
                    JSONObject all = new JSONObject(body);
                    Iterator<String> it = all.keys();
                    while (it.hasNext()) {
                        String k = it.next();
                        rows.add(new String[]{k});
                        objs.add(all.getJSONObject(k));
                    }
                }
                runOnUiThread(() -> render(rows, objs));
            } catch (Exception e) { err(e); }
        }).start();
    }

    private void render(List<String[]> rows, List<JSONObject> objs) {
        list.removeAllViews();
        int on = 0;
        // newest first
        Integer[] ord = new Integer[rows.size()];
        for (int i = 0; i < ord.length; i++) ord[i] = i;
        java.util.Arrays.sort(ord, (a, b) -> Long.compare(objs.get(b).optLong("created"), objs.get(a).optLong("created")));
        SimpleDateFormat f = new SimpleDateFormat("dd/MM HH:mm", Locale.US);
        for (int i : ord) {
            String code = rows.get(i)[0];
            JSONObject o = objs.get(i);
            boolean active = o.optBoolean("active", false);
            if (active) on++;
            LinearLayout card = new LinearLayout(this);
            card.setOrientation(LinearLayout.VERTICAL);
            GradientDrawable g = new GradientDrawable();
            g.setColor(CARD);
            g.setCornerRadius(dp(10));
            card.setBackground(g);
            card.setPadding(dp(14), dp(12), dp(14), dp(12));
            card.addView(text(code + "   " + (active ? "✅ សកម្ម" : "⏸ ផ្អាក"), 18, active ? GREEN : RED, true));
            String note = o.optString("note", "");
            if (!note.isEmpty()) card.addView(text(note, 15, Color.WHITE, false));
            String dev = o.optString("deviceName", "");
            long at = o.optLong("boundAt", 0);
            card.addView(text(dev.isEmpty() ? "មិនទាន់មានឧបករណ៍ប្រើ"
                    : "📱 " + dev + (at > 0 ? " · " + f.format(new Date(at)) : ""), 13, MUTED, false));

            LinearLayout bt = new LinearLayout(this);
            bt.setPadding(0, dp(8), 0, 0);
            Button pause = button(active ? "⏸ ផ្អាក" : "▶ បើកវិញ", active ? Color.parseColor("#5C1A1A") : Color.parseColor("#1B5E20"), Color.WHITE);
            pause.setOnClickListener(v -> patch(code, "{\"active\":" + !active + "}"));
            Button cp = button("📋", Color.parseColor("#333333"), Color.WHITE);
            cp.setOnClickListener(v -> copy(code));
            Button free = button("🔓 ដោះឧបករណ៍", Color.parseColor("#333333"), Color.WHITE);
            free.setOnClickListener(v -> patch(code, "{\"device\":null,\"deviceName\":null,\"boundAt\":null}"));
            Button del = button("🗑", Color.parseColor("#333333"), RED);
            del.setOnClickListener(v -> new AlertDialog.Builder(this).setTitle("លុបកូដ " + code + "?")
                    .setMessage("ឧបករណ៍ដែលកំពុងប្រើកូដនេះនឹងមិនអាចប្រើ app បានទៀតទេ")
                    .setPositiveButton("លុប", (d, w) -> delete(code)).setNegativeButton("បោះបង់", null).show());
            bt.addView(pause, new LinearLayout.LayoutParams(0, dp(44), 3));
            bt.addView(cp, lp(1));
            bt.addView(free, lp(3));
            bt.addView(del, lp(1));
            card.addView(bt);
            LinearLayout.LayoutParams cl = new LinearLayout.LayoutParams(-1, -2);
            cl.bottomMargin = dp(10);
            list.addView(card, cl);
        }
        status.setText("កូដសរុប " + rows.size() + " · សកម្ម " + on);
    }

    private LinearLayout.LayoutParams lp(int w) {
        LinearLayout.LayoutParams l = new LinearLayout.LayoutParams(0, dp(44), w);
        l.leftMargin = dp(6);
        return l;
    }

    private void patch(String code, String json) {
        new Thread(() -> {
            try { Fb.db(this, "PATCH", "/codes/" + code, json); runOnUiThread(this::load); } catch (Exception e) { err(e); }
        }).start();
    }

    private void delete(String code) {
        new Thread(() -> {
            try { Fb.db(this, "DELETE", "/codes/" + code, null); runOnUiThread(this::load); } catch (Exception e) { err(e); }
        }).start();
    }

    private void copy(String s) {
        ((ClipboardManager) getSystemService(CLIPBOARD_SERVICE)).setPrimaryClip(ClipData.newPlainText("code", s));
        Toast.makeText(this, "បាន copy " + s, Toast.LENGTH_SHORT).show();
    }

    private void err(Exception e) {
        runOnUiThread(() -> {
            String m = String.valueOf(e.getMessage());
            if (status != null) status.setText("⚠ " + (m.contains("Permission") ? "គ្មានសិទ្ធិ · សូមចូលម្តងទៀត" : "មិនអាចភ្ជាប់ server"));
            Toast.makeText(this, m.length() > 120 ? m.substring(0, 120) : m, Toast.LENGTH_LONG).show();
        });
    }
}
