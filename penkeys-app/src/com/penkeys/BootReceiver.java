package com.penkeys;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.os.Build;

/** 开机后如果之前启用了服务则自动恢复。 */
public class BootReceiver extends BroadcastReceiver {

    @Override
    public void onReceive(Context context, Intent intent) {
        if (intent == null || !Intent.ACTION_BOOT_COMPLETED.equals(intent.getAction())) return;
        boolean enabled = context
                .getSharedPreferences(PenKeyService.PREFS, Context.MODE_PRIVATE)
                .getBoolean("enabled", false);
        if (!enabled) return;
        Intent s = new Intent(context, PenKeyService.class);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            context.startForegroundService(s);
        } else {
            context.startService(s);
        }
    }
}
