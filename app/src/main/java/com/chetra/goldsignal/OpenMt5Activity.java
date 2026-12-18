package com.chetra.goldsignal;

import android.app.Activity;
import android.content.Intent;
import android.os.Build;
import android.os.Bundle;

/** Tapped from a signal notification: switch the floating window to that symbol and open MetaTrader 5. */
public class OpenMt5Activity extends Activity {
    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        String sym = getIntent().getStringExtra("sym");
        if (sym != null) SignalService.setSym(getApplicationContext(), sym);
        SignalService.prefs(this).edit().putBoolean("ov_on", true).apply();
        try {
            Intent s = new Intent(this, SignalService.class).setAction(SignalService.ACTION_OVERLAY_SHOW);
            if (Build.VERSION.SDK_INT >= 26) startForegroundService(s);
            else startService(s);
        } catch (Exception ignored) {
        }
        Intent mt5 = getPackageManager().getLaunchIntentForPackage(Overlay.MT5);
        if (mt5 == null) mt5 = new Intent(this, MainActivity.class);
        mt5.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        try { startActivity(mt5); } catch (Exception ignored) {}
        finish();
    }
}
