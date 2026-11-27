package com.smrnw.svcleaner;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/** After a restart or an update of the app the schedule is checked once more. */
public final class BootReceiver extends BroadcastReceiver {

    @Override
    public void onReceive(Context context, Intent intent) {
        AutoClean.schedule(context.getApplicationContext());
    }
}
