package com.chetra.goldsignal;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/** "⏹ ឈប់រោទ៍" button / swipe on an alarm notification. */
public class StopAlarmReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context c, Intent i) {
        SignalService.alarmStop = true;
    }
}
