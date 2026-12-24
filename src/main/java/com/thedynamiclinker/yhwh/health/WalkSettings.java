package com.thedynamiclinker.yhwh.health;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.ScrollView;
import android.widget.TextView;

final class WalkSettings {
    static void show(Activity activity, WalkStore store, Runnable afterSave) {
        int inset = Math.round(24 * activity.getResources().getDisplayMetrics().density);
        ScrollView scroll = new ScrollView(activity);
        LinearLayout form = new LinearLayout(activity);
        form.setOrientation(LinearLayout.VERTICAL);
        form.setPadding(inset, inset / 2, inset, 0);
        scroll.addView(form);

        EditText goal = field(form, R.string.walk_target, store.goal());
        EditText stride = field(form, R.string.walk_stride, store.strideCm());
        RadioGroup units = new RadioGroup(activity);
        units.setOrientation(LinearLayout.HORIZONTAL);
        RadioButton km = unit(units, R.string.walk_metric);
        RadioButton mi = unit(units, R.string.walk_imperial);
        units.check((store.miles() ? mi : km).getId());
        form.addView(units);

        EditText rate = field(form, R.string.walk_kcal, store.kcalPerThousand());
        rate.setHint(R.string.walk_kcal_off);
        TextView hint = new TextView(activity);
        hint.setText(R.string.walk_kcal_hint);
        hint.setTextColor(activity.getColor(R.color.muted));
        hint.setTextSize(13);
        hint.setPadding(0, 0, 0, inset / 2);
        form.addView(hint);
        CheckBox alerts = checkBox(form, R.string.walk_alerts, store.alertsEnabled());
        CheckBox starts = checkBox(form, R.string.walk_start_alerts, store.alertStarts());
        CheckBox quiet = checkBox(form, R.string.walk_quiet_alerts, store.quietAlerts());
        starts.setEnabled(alerts.isChecked());
        quiet.setEnabled(alerts.isChecked());
        alerts.setOnCheckedChangeListener((button, enabled) -> {
            starts.setEnabled(enabled);
            quiet.setEnabled(enabled);
        });

        AlertDialog dialog = new AlertDialog.Builder(activity)
                .setTitle(R.string.walk_settings)
                .setView(scroll)
                .setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton(R.string.walk_save, null)
                .show();
        // Validate before dismissing so bad input never partially updates the settings.
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(view -> {
            int target = number(goal, false);
            if (target < 0) return;
            int cm = number(stride, false);
            if (cm < 0) return;
            int kcal = number(rate, true);
            if (kcal < 0) return;
            store.setGoal(target);
            store.setStrideCm(cm);
            store.setMiles(mi.isChecked());
            store.setKcalPerThousand(kcal);
            store.setAlertPreferences(alerts.isChecked(), starts.isChecked(), quiet.isChecked());
            dialog.dismiss();
            afterSave.run();
        });
    }

    private static CheckBox checkBox(LinearLayout form, int label, boolean checked) {
        CheckBox choice = new CheckBox(form.getContext());
        choice.setText(label);
        choice.setChecked(checked);
        choice.setMinHeight(Math.round(48 * form.getResources().getDisplayMetrics().density));
        form.addView(choice);
        return choice;
    }

    private static EditText field(LinearLayout form, int title, int value) {
        Context context = form.getContext();
        LinearLayout row = new LinearLayout(context);
        row.setGravity(Gravity.CENTER_VERTICAL);
        EditText input = new EditText(context);
        input.setId(View.generateViewId());
        input.setInputType(InputType.TYPE_CLASS_NUMBER);
        input.setSelectAllOnFocus(true);
        input.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
        input.setMinHeight(Math.round(48 * context.getResources().getDisplayMetrics().density));
        if (value > 0) input.setText(Integer.toString(value));
        TextView label = new TextView(context);
        label.setLabelFor(input.getId());
        label.setText(title);
        label.setTextSize(15);
        label.setTextColor(context.getColor(R.color.text));
        row.addView(label, new LinearLayout.LayoutParams(0, -2, 3));
        row.addView(input, new LinearLayout.LayoutParams(0, -2, 2));
        form.addView(row);
        return input;
    }

    private static RadioButton unit(RadioGroup units, int title) {
        RadioButton button = new RadioButton(units.getContext());
        button.setId(View.generateViewId());
        button.setText(title);
        button.setMinHeight(Math.round(48 * units.getResources().getDisplayMetrics().density));
        units.addView(button, new RadioGroup.LayoutParams(0, -2, 1));
        return button;
    }

    private static int number(EditText field, boolean optional) {
        String text = field.getText().toString().trim();
        if (optional && text.isEmpty()) return 0;
        try {
            int value = Integer.parseInt(text);
            if (value > 0 || optional && value == 0) return value;
        } catch (NumberFormatException ignored) {
            // A blank required field or an overflowing input needs an inline error.
        }
        field.requestFocus();
        field.setError(field.getContext().getString(optional ? R.string.walk_rate_invalid : R.string.walk_positive));
        return -1;
    }
}
