package com.thedynamiclinker.yhwh.health;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

public final class TrackingReceiver extends BroadcastReceiver {
    static final String CHECK_END = "com.thedynamiclinker.yhwh.health.CHECK_END";

    @Override public void onReceive(Context context, Intent intent) {
        String action = intent.getAction();
        if (CHECK_END.equals(action)) {
            TrackingService.checkWalkEnd(context);
        } else if (Intent.ACTION_BOOT_COMPLETED.equals(action) || Intent.ACTION_MY_PACKAGE_REPLACED.equals(action)) {
            WalkStore store = new WalkStore(context);
            if (store.enabled() && !store.paused() && TrackingService.motionAllowed(context)
                    && TrackingService.supportsSteps(context)) {
                TrackingService.start(context);
            }
        }
    }
}
