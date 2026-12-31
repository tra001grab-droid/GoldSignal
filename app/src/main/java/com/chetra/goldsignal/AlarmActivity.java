package com.chetra.goldsignal;

import android.app.Activity;
import android.graphics.Color;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

/** Shown over the lock screen while an alarm rings: Volume Up or Down (or the button) stops it. */
public class AlarmActivity extends Activity {
    private final Handler h = new Handler(Looper.getMainLooper());

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        if (Build.VERSION.SDK_INT >= 27) { setShowWhenLocked(true); setTurnScreenOn(true); }
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED
                | WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON | WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        float d = getResources().getDisplayMetrics().density;
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setGravity(Gravity.CENTER);
        root.setBackgroundColor(Color.parseColor("#111111"));
        root.setPadding((int) (24 * d), 0, (int) (24 * d), 0);
        TextView t = new TextView(this);
        t.setText("⏰ " + getIntent().getStringExtra("title"));
        t.setTextSize(24);
        t.setTextColor(Color.parseColor("#F2B807"));
        t.setGravity(Gravity.CENTER);
        root.addView(t);
        TextView s = new TextView(this);
        s.setText(getIntent().getStringExtra("text"));
        s.setTextSize(15);
        s.setTextColor(Color.LTGRAY);
        s.setGravity(Gravity.CENTER);
        s.setPadding(0, (int) (12 * d), 0, (int) (28 * d));
        root.addView(s);
        Button stop = new Button(this);
        stop.setText("⏹ ឈប់រោទ៍");
        stop.setTextSize(22);
        stop.setBackgroundColor(Color.parseColor("#F2B807"));
        stop.setTextColor(Color.BLACK);
        stop.setOnClickListener(v -> stopAlarm());
        root.addView(stop, new LinearLayout.LayoutParams(-1, (int) (72 * d)));
        setContentView(root);
        h.postDelayed(watch, 500);
    }

    private final Runnable watch = new Runnable() {
        @Override public void run() {
            if (!SignalService.alarmRunning) finish(); else h.postDelayed(this, 500);
        }
    };

    private void stopAlarm() {
        SignalService.alarmStop = true;
        finish();
    }

    @Override
    public boolean onKeyDown(int code, KeyEvent e) {
        if (code == KeyEvent.KEYCODE_VOLUME_UP || code == KeyEvent.KEYCODE_VOLUME_DOWN) { stopAlarm(); return true; }
        return super.onKeyDown(code, e);
    }

    @Override
    protected void onDestroy() {
        h.removeCallbacksAndMessages(null);
        super.onDestroy();
    }
}
