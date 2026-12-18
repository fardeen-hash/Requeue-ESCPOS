package com.reque.printer.relay;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/** Restarts the relay after a reboot if the user left it on. */
public class RelayBootReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context context, Intent intent) {
        if (!Intent.ACTION_BOOT_COMPLETED.equals(intent.getAction())) return;
        RelayStore s = new RelayStore(context);
        if (s.enabled() && s.load() != null) RelayService.start(context);
    }
}
