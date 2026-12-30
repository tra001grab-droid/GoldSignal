package com.chetra.goldsignal;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Color;
import android.os.Bundle;
import android.text.InputType;
import android.view.Gravity;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;

/** Shown instead of the app until a valid code is entered (first run, paused code, or moved to another device). */
public class LicenseActivity extends Activity {
    private TextView msg;
    private Button go;
    private EditText in;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        float d = getResources().getDisplayMetrics().density;
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Color.parseColor("#111111"));
        root.setGravity(Gravity.CENTER_HORIZONTAL);
        int pad = (int) (24 * d);
        root.setPadding(pad, (int) (80 * d), pad, pad);

        TextView t = new TextView(this);
        t.setText("Gold Signal");
        t.setTextSize(30);
        t.setTextColor(Color.parseColor("#F2B807"));
        t.setGravity(Gravity.CENTER);
        root.addView(t);

        TextView sub = new TextView(this);
        sub.setText("សូមបញ្ចូលលេខកូដ (Enter Code)");
        sub.setTextSize(17);
        sub.setTextColor(Color.WHITE);
        sub.setGravity(Gravity.CENTER);
        sub.setPadding(0, (int) (24 * d), 0, (int) (12 * d));
        root.addView(sub);

        in = new EditText(this);
        in.setHint("ឧ. ABCD2345");
        in.setTextSize(22);
        in.setTextColor(Color.WHITE);
        in.setHintTextColor(Color.GRAY);
        in.setGravity(Gravity.CENTER);
        in.setSingleLine(true);
        in.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        root.addView(in, new LinearLayout.LayoutParams(-1, -2));

        go = new Button(this);
        go.setText("បញ្ចូល");
        go.setTextSize(18);
        go.setBackgroundColor(Color.parseColor("#F2B807"));
        go.setTextColor(Color.BLACK);
        LinearLayout.LayoutParams gl = new LinearLayout.LayoutParams(-1, (int) (56 * d));
        gl.topMargin = (int) (16 * d);
        root.addView(go, gl);

        msg = new TextView(this);
        msg.setTextSize(15);
        msg.setTextColor(Color.parseColor("#FF6B6B"));
        msg.setGravity(Gravity.CENTER);
        msg.setPadding(0, (int) (20 * d), 0, 0);
        root.addView(msg);

        String why = License.reason(this);
        if (!why.isEmpty()) msg.setText(why);

        go.setOnClickListener(v -> {
            String code = in.getText().toString();
            go.setEnabled(false);
            msg.setTextColor(Color.LTGRAY);
            msg.setText("កំពុងពិនិត្យ…");
            new Thread(() -> {
                String err = License.activate(this, code);
                runOnUiThread(() -> {
                    go.setEnabled(true);
                    if (err == null) {
                        startActivity(new Intent(this, MainActivity.class));
                        finish();
                    } else {
                        msg.setTextColor(Color.parseColor("#FF6B6B"));
                        msg.setText(err);
                    }
                });
            }).start();
        });
        setContentView(root);
    }
}
