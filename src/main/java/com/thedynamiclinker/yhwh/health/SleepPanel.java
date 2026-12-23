package com.thedynamiclinker.yhwh.health;

import android.Manifest;
import android.annotation.SuppressLint;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.net.Uri;
import android.provider.Settings;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.ScrollView;
import android.widget.TextView;
import java.text.NumberFormat;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.format.FormatStyle;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.TimeUnit;

@SuppressLint("ViewConstructor") // MainActivity creates this view to provide the permission host.
final class SleepPanel extends ScrollView {
    private static final int REQUEST_MOTION = 207;
    private static final String ASKED_MOTION = "asked_motion_for_sleep";
    private final Activity activity;
    private final SleepTracking tracker;
    private final TextView duration;
    private final TextView interval;
    private final TextView status;
    private final Button action;
    private final Button disable;
    private final Button history;
    private final Runnable observer = this::render;

    SleepPanel(Activity activity) {
        super(activity);
        this.activity = activity;
        tracker = SleepTracking.get(activity);
        setFillViewport(true);
        setVerticalScrollBarEnabled(false);
        inflate(activity, R.layout.sleep_panel, this);
        duration = findViewById(R.id.sleep_duration);
        interval = findViewById(R.id.sleep_interval);
        status = findViewById(R.id.sleep_status);
        action = findViewById(R.id.sleep_action);
        disable = findViewById(R.id.sleep_disable);
        history = findViewById(R.id.sleep_history);
        action.setOnClickListener(view -> start());
        disable.setOnClickListener(view -> tracker.disable());
        history.setOnClickListener(view -> showHistory());
        findViewById(R.id.sleep_chart).setOnClickListener(view -> HistoryActivity.sleepWeek(activity));
        findViewById(R.id.sleep_overlay).setOnClickListener(view -> HistoryActivity.overlay(activity));
        duration.setOnClickListener(view -> {
            var sessions = tracker.sessions();
            if (!sessions.isEmpty()) HistoryActivity.open(activity, Instant.ofEpochMilli(sessions.get(0).endMillis() - 1)
                .atZone(ZoneId.systemDefault()).toLocalDate(), true);
            else HistoryActivity.sleepWeek(activity);
        });
        ViewGroup page = findViewById(R.id.sleep_page);
        int maxWidth = Math.round(528 * getResources().getDisplayMetrics().density);
        addOnLayoutChangeListener((view, left, top, right, bottom, oldLeft, oldTop, oldRight, oldBottom) -> {
            int width = Math.min(maxWidth, right - left - getPaddingLeft() - getPaddingRight());
            ViewGroup.LayoutParams params = page.getLayoutParams();
            if (width > 0 && params.width != width) {
                params.width = width;
                page.setLayoutParams(params);
            }
        });
        render();
    }

    @Override protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        tracker.observe(observer);
    }

    @Override protected void onDetachedFromWindow() {
        tracker.removeObserver(observer);
        super.onDetachedFromWindow();
    }

    void refresh() {
        tracker.refresh();
        render();
    }

    boolean onPermissionsResult(int requestCode) {
        if (requestCode != REQUEST_MOTION) return false;
        if (tracker.allowed()) tracker.enable();
        else render();
        return true;
    }

    private void start() {
        if (!tracker.available()) return;
        if (tracker.allowed()) {
            tracker.enable();
            return;
        }
        var preferences = activity.getSharedPreferences("sleep_sessions", Activity.MODE_PRIVATE);
        if (preferences.getBoolean(ASKED_MOTION, false)
                && !activity.shouldShowRequestPermissionRationale(Manifest.permission.ACTIVITY_RECOGNITION)) {
            activity.startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                Uri.fromParts("package", activity.getPackageName(), null)));
            return;
        }
        preferences.edit().putBoolean(ASKED_MOTION, true).apply();
        activity.requestPermissions(new String[] { Manifest.permission.ACTIVITY_RECOGNITION }, REQUEST_MOTION);
    }

    private void render() {
        boolean available = tracker.available();
        boolean allowed = tracker.allowed();
        boolean enabled = tracker.enabled();
        boolean failed = tracker.failed();
        int current = !available ? R.string.sleep_unavailable
            : !enabled ? R.string.sleep_off
            : !allowed ? R.string.sleep_needs_motion
            : failed ? R.string.sleep_failed
            : tracker.registered() ? R.string.sleep_on : R.string.sleep_starting;
        status.setText(current);
        action.setVisibility(available && (!enabled || !allowed || failed) ? VISIBLE : GONE);
        action.setText(!enabled ? R.string.sleep_enable : !allowed ? R.string.allow_activity : R.string.sleep_retry);
        disable.setVisibility(enabled ? VISIBLE : GONE);

        List<SleepLog.Session> sessions = tracker.sessions();
        history.setVisibility(sessions.isEmpty() ? GONE : VISIBLE);
        if (sessions.isEmpty()) {
            duration.setText(R.string.sleep_no_estimate);
            interval.setText(R.string.sleep_wait_for_wake);
        } else {
            SleepLog.Session last = sessions.get(0);
            duration.setText(duration(last));
            interval.setText(details(last));
        }
    }

    private String duration(SleepLog.Session session) {
        long minutes = TimeUnit.MILLISECONDS.toMinutes(session.endMillis() - session.startMillis());
        NumberFormat numbers = NumberFormat.getIntegerInstance(locale());
        if (minutes < 60) return activity.getString(R.string.sleep_minutes_format, numbers.format(minutes));
        return activity.getString(R.string.sleep_duration_format, numbers.format(minutes / 60), numbers.format(minutes % 60));
    }

    private String details(SleepLog.Session session) {
        DateTimeFormatter formatter = DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM, FormatStyle.SHORT)
            .withLocale(locale()).withZone(ZoneId.systemDefault());
        String range = activity.getString(R.string.sleep_times,
            formatter.format(Instant.ofEpochMilli(session.startMillis())),
            formatter.format(Instant.ofEpochMilli(session.endMillis())));
        return session.incomplete() ? range + "\n" + activity.getString(R.string.sleep_incomplete) : range;
    }

    private Locale locale() { return getResources().getConfiguration().getLocales().get(0); }

    private void showHistory() {
        List<SleepLog.Session> sessions = tracker.sessions();
        String[] rows = new String[sessions.size()];
        for (int i = 0; i < sessions.size(); i++) rows[i] = duration(sessions.get(i)) + "\n" + details(sessions.get(i));
        new AlertDialog.Builder(activity).setTitle(R.string.sleep_history).setItems(rows, (dialog, i) ->
                HistoryActivity.open(activity, Instant.ofEpochMilli(sessions.get(i).endMillis() - 1)
                    .atZone(ZoneId.systemDefault()).toLocalDate(), true))
            .setNegativeButton(android.R.string.ok, null)
            .setNeutralButton(R.string.sleep_clear_history, (dialog, which) ->
                new AlertDialog.Builder(activity).setTitle(R.string.sleep_clear_history)
                    .setMessage(R.string.sleep_clear_explanation)
                    .setNegativeButton(android.R.string.cancel, null)
                    .setPositiveButton(R.string.sleep_clear, (confirm, yes) -> tracker.clearHistory())
                    .show())
            .show();
    }
}
