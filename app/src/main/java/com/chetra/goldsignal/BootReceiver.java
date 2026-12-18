package com.chetra.goldsignal;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/** Restart monitoring after the phone reboots or the app is updated. */
public class BootReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context c, Intent i) {
        SignalService.ensureRunning(c.getApplicationContext());
    }
}
