package com.thedynamiclinker.yhwh.health;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.net.Uri;
import android.provider.Settings;
import android.widget.Toast;

/** Called only from the feature that needs access or its permission callback. */
final class PermissionHelp {
    static final int WALK_SETTINGS = 501, SLEEP_SETTINGS = 502;
    private static final String ASKED_MOTION = "asked_motion";

    private PermissionHelp() {}

    static void requestMotion(Activity activity, int request, int settings) {
        // Walk and Sleep share the same Android grant, including prior denials.
        var prefs = activity.getSharedPreferences("walking", Activity.MODE_PRIVATE);
        boolean asked = prefs.getBoolean(ASKED_MOTION, false) ||
                activity.getSharedPreferences("sleep_sessions", Activity.MODE_PRIVATE)
                        .getBoolean("asked_motion_for_sleep", false);
        if (asked && !activity.shouldShowRequestPermissionRationale(Manifest.permission.ACTIVITY_RECOGNITION)) {
            motionDenied(activity, settings);
            return;
        }
        prefs.edit().putBoolean(ASKED_MOTION, true).apply();
        activity.requestPermissions(new String[]{ Manifest.permission.ACTIVITY_RECOGNITION }, request);
    }

    static void motionDenied(Activity activity, int settings) {
        String reason = settings == SLEEP_SETTINGS ? "estimate sleep" : "count steps";
        offer(activity, "Physical activity access",
                "To " + reason + ", allow Physical activity under Permissions in the app’s Android settings.",
                () -> open(activity, details(activity), settings));
    }

    static void offer(Activity activity, String title, String message, Runnable open) {
        if (activity.isFinishing() || activity.isDestroyed()) return;
        new AlertDialog.Builder(activity).setTitle(title).setMessage(message)
                .setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton("Open settings", (dialog, button) -> open.run()).show();
    }

    private static Intent details(Activity activity) {
        return new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                Uri.fromParts("package", activity.getPackageName(), null));
    }

    static void open(Activity activity, Intent intent, int request) {
        try {
            activity.startActivityForResult(intent, request);
        } catch (ActivityNotFoundException | SecurityException unavailable) {
            if (!Settings.ACTION_APPLICATION_DETAILS_SETTINGS.equals(intent.getAction())) {
                open(activity, details(activity), request);
            } else {
                Toast.makeText(activity, "Open YHWH Health in Android Settings → Apps.", Toast.LENGTH_LONG).show();
            }
        }
    }
}
