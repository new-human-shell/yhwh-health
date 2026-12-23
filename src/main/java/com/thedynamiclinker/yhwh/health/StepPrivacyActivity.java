package com.thedynamiclinker.yhwh.health;

import android.app.Activity;
import android.app.AlertDialog;
import android.os.Bundle;

/** Opened by Android's Health Connect permission screen. */
public final class StepPrivacyActivity extends Activity {
    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        new AlertDialog.Builder(this)
                .setTitle("Step data in YHWH Health")
                .setMessage("When you select Health Connect in History, YHWH Health reads step "
                        + "totals, times and source apps to draw your charts. You can compare "
                        + "these steps with sleep intervals saved on this phone.\n\n"
                        + "The app keeps these readings in memory while you browse. It does "
                        + "not copy them to your local step log, upload them, read them in "
                        + "the background or write data to Health Connect.\n\n"
                        + "Select This phone in History to return to the local counter. "
                        + "You can revoke step access at any time in Health Connect settings.")
                .setPositiveButton(android.R.string.ok, null)
                .setOnDismissListener(dialog -> finish())
                .show();
    }
}
