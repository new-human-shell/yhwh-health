package com.thedynamiclinker.yhwh.health;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.app.NotificationManager;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;
import androidx.core.content.ContextCompat;
import java.math.RoundingMode;
import java.text.NumberFormat;
import java.time.LocalDate;
import java.util.Locale;

public final class MainActivity extends Activity {
    private static final int SETUP_PERMISSIONS = 1;
    private static final int NOTIFICATIONS_PERMISSION = 2;
    private static final String ASKED_NOTIFICATIONS = "asked_notifications";

    // A single sensor update can change the day, minute and count together.
    private final Runnable refresh = this::render;
    private final SharedPreferences.OnSharedPreferenceChangeListener changes = (prefs, key) -> {
        View root = getWindow().getDecorView();
        root.removeCallbacks(refresh);
        root.post(refresh);
    };
    private final BroadcastReceiver dateChanges = new BroadcastReceiver() {
        @Override public void onReceive(Context context, Intent intent) {
            if (selectedTab == Tab.DIET) diet.refresh();
            if (selectedTab == Tab.SLEEP) sleep.refresh();
            render();
        }
    };

    private static final String SELECTED_TAB = "selected_tab";
    private enum Tab { WALK, DIET, SLEEP }

    private BackupPicker backups;
    private DietPanel diet;
    private SleepPanel sleep;
    private Tab selectedTab;
    private static final int WORKSHOP = 317;
    private HealthWorkshop workshop;
    private WalkStore store;
    private boolean supportsSteps;
    private TextView today;
    private TextView distance;
    private ProgressBar goalMeter;
    private Button goal;
    private TextView steps;
    private StepHistoryView stepHistory;
    private TextView message;
    private TextView status;
    private Button tracking;
    private Button notifications;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        store = new WalkStore(this);
        supportsSteps = TrackingService.supportsSteps(this);
        setContentView(R.layout.health_tabs);
        backups = getLastNonConfigurationInstance() instanceof BackupPicker prior
                ? prior : new BackupPicker(this);
        diet = new DietPanel(this);
        ((FrameLayout) findViewById(R.id.diet_host)).addView(diet, new FrameLayout.LayoutParams(-1, -1));
        sleep = new SleepPanel(this);
        ((FrameLayout) findViewById(R.id.sleep_host)).addView(sleep, new FrameLayout.LayoutParams(-1, -1));
        findViewById(R.id.walk_tab).setOnClickListener(view -> showTab(Tab.WALK));
        findViewById(R.id.diet_tab).setOnClickListener(view -> showTab(Tab.DIET));
        findViewById(R.id.sleep_tab).setOnClickListener(view -> showTab(Tab.SLEEP));
        workshop = new HealthWorkshop(this);
        findViewById(R.id.health_agent).setOnClickListener(v -> openWorkshop(false));
        findViewById(R.id.health_tools).setOnClickListener(v -> openWorkshop(true));
        showTab(state == null ? Tab.valueOf(workshop.initialTab()) : Tab.valueOf(state.getString(SELECTED_TAB, Tab.WALK.name())));

        today = findViewById(R.id.walk_today_title);
        distance = findViewById(R.id.distance);
        goalMeter = findViewById(R.id.walk_goal_meter);
        goal = findViewById(R.id.edit_walk_goal);
        goal.setOnClickListener(view -> settings());
        findViewById(R.id.open_walk_settings).setOnClickListener(view -> settings());
        findViewById(R.id.walk_today_details).setOnClickListener(
                view -> HistoryActivity.open(this, LocalDate.now(), false));
        steps = findViewById(R.id.steps);
        stepHistory = findViewById(R.id.step_history);
        stepHistory.bind(store);
        message = findViewById(R.id.message);
        status = findViewById(R.id.status);
        tracking = findViewById(R.id.tracking);
        notifications = findViewById(R.id.notifications);
        findViewById(R.id.walk_panel).setClipToOutline(true);
        findViewById(R.id.yhwh_avatar).setClipToOutline(true);

        View viewport = findViewById(R.id.viewport);
        View page = findViewById(R.id.page);
        int maxWidth = Math.round(528 * getResources().getDisplayMetrics().density);
        viewport.addOnLayoutChangeListener((view, left, top, right, bottom, oldLeft, oldTop, oldRight, oldBottom) -> {
            int width = Math.min(maxWidth, right - left - view.getPaddingLeft() - view.getPaddingRight());
            ViewGroup.LayoutParams params = page.getLayoutParams();
            if (width > 0 && params.width != width) {
                params.width = width;
                page.setLayoutParams(params);
            }
        });

        tracking.setBackgroundResource(R.drawable.start_button);
        tracking.setTextColor(getColor(R.color.background));
        tracking.setOnClickListener(view -> toggleTracking());
        notifications.setOnClickListener(view -> openNotificationSettings());
        if (state == null) explainPreviousVersion();
    }

    private void openWorkshop(boolean tools) {
        startActivityForResult(new Intent(this, app.optagent.AgentActivity.class)
                .putExtra("toolsOnly", tools), WORKSHOP);
    }

    private void explainPreviousVersion() {
        String previous = "com.thedynamiclinker.yhwh.health";
        String seen = "legacy_notice_seen";
        if (getPackageName().equals(previous) || store.preferences.getBoolean(seen, false)) return;
        try {
            getPackageManager().getApplicationInfo(previous, 0);
        } catch (PackageManager.NameNotFoundException absent) {
            return;
        }
        new AlertDialog.Builder(this)
            .setTitle("Older copy installed")
            .setMessage("Android still has the original copy of YHWH Health. You can silence or uninstall "
                + "that copy in its app settings. Uninstalling erases the older copy’s private records.")
            .setPositiveButton("Old app settings", (dialog, which) ->
                startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    Uri.fromParts("package", previous, null))))
            .setNegativeButton("Dismiss", null)
            .setOnDismissListener(dialog -> store.preferences.edit().putBoolean(seen, true).apply())
            .show();
    }

    private void showTab(Tab tab) {
        selectedTab = tab;
        findViewById(R.id.viewport).setVisibility(tab == Tab.WALK ? View.VISIBLE : View.GONE);
        findViewById(R.id.diet_host).setVisibility(tab == Tab.DIET ? View.VISIBLE : View.GONE);
        findViewById(R.id.sleep_host).setVisibility(tab == Tab.SLEEP ? View.VISIBLE : View.GONE);
        selectTab(findViewById(R.id.walk_tab), tab == Tab.WALK);
        selectTab(findViewById(R.id.diet_tab), tab == Tab.DIET);
        selectTab(findViewById(R.id.sleep_tab), tab == Tab.SLEEP);
        if (tab == Tab.DIET) diet.refresh();
        if (tab == Tab.SLEEP) sleep.refresh();
    }

    private void selectTab(Button tab, boolean selected) {
        tab.setSelected(selected);
        tab.setTextColor(getColor(selected ? R.color.background : R.color.muted));
        tab.setBackgroundResource(selected ? R.drawable.start_button : android.R.drawable.list_selector_background);
        workshop.tintTab(tab, selected);
    }

    @Override protected void onSaveInstanceState(Bundle state) {
        state.putString(SELECTED_TAB, selectedTab.name());
        super.onSaveInstanceState(state);
    }

    @Override protected void onStart() {
        super.onStart();
        store.preferences.registerOnSharedPreferenceChangeListener(changes);
        IntentFilter filter = new IntentFilter(Intent.ACTION_DATE_CHANGED);
        filter.addAction(Intent.ACTION_TIME_CHANGED);
        filter.addAction(Intent.ACTION_TIMEZONE_CHANGED);
        filter.addAction(TrackingService.STATE_CHANGED);
        ContextCompat.registerReceiver(this, dateChanges, filter, ContextCompat.RECEIVER_NOT_EXPORTED);
    }

    @Override public Object onRetainNonConfigurationInstance() {
        return backups;
    }

    @Override protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        if (request == PermissionHelp.WALK_SETTINGS || request == PermissionHelp.SLEEP_SETTINGS) {
            if (!TrackingService.motionAllowed(this)) {
                Toast.makeText(this, "Physical activity access is still off.", Toast.LENGTH_SHORT).show();
            } else if (request == PermissionHelp.SLEEP_SETTINGS) {
                sleep.enableAfterPermission();
            } else if (supportsSteps) {
                startFromButton();
            }
            return;
        }
        if (request == WORKSHOP) {
            if (result == RESULT_OK && data != null) {
                String screen = data.getStringExtra("healthScreen");
                if (HealthWorkshop.destination(screen)) {
                    switch (screen) {
                        case "history" -> HistoryActivity.open(this, LocalDate.now(), false);
                        case "settings" -> settings();
                        default -> showTab(Tab.valueOf(screen));
                    }
                }
            }
            return;
        }
        backups.result(request, result, data);
    }

    @Override protected void onPause() {
        backups.detach();
        super.onPause();
    }

    @Override protected void onResume() {
        super.onResume();
        workshop.refresh();
        showTab(selectedTab);
        backups.attach(this, () -> {
            diet.refresh();
            sleep.refresh();
            render();
        });
        if (selectedTab != Tab.SLEEP) sleep.refresh();
        if (supportsSteps && !store.paused() && TrackingService.motionAllowed(this)
                && (store.enabled() || Build.VERSION.SDK_INT >= 29)) {
            beginTracking();
        }
        render();
    }

    @Override protected void onStop() {
        unregisterReceiver(dateChanges);
        store.preferences.unregisterOnSharedPreferenceChangeListener(changes);
        getWindow().getDecorView().removeCallbacks(refresh);
        super.onStop();
    }

    private void render() {
        int total = store.stepsToday();
        Locale locale = getResources().getConfiguration().getLocales().get(0);
        boolean paused = store.paused();
        today.setText(paused ? R.string.walk_today_paused : R.string.walk_today);
        NumberFormat integers = NumberFormat.getIntegerInstance(locale);
        steps.setText(integers.format(total));
        NumberFormat decimals = NumberFormat.getNumberInstance(locale);
        decimals.setMinimumFractionDigits(2);
        decimals.setMaximumFractionDigits(2);
        String length = decimals.format(store.estimate(total));
        String unit = getString(store.miles() ? R.string.miles : R.string.kilometers);
        int rate = store.kcalPerThousand();
        distance.setText(rate > 0
                ? getString(R.string.walk_summary_energy, length, unit,
                        integers.format(Math.round(total * (double) rate / 1_000)))
                : getString(R.string.walk_summary_distance, length, unit));

        int target = store.goal();
        goalMeter.setMax(target);
        goalMeter.setProgress(Math.min(total, target));
        NumberFormat percent = NumberFormat.getPercentInstance(locale);
        percent.setRoundingMode(RoundingMode.DOWN);
        goal.setText(total >= target
                ? getString(R.string.walk_goal_complete, integers.format(target))
                : getString(R.string.walk_goal_progress, integers.format(target),
                        percent.format((double) total / target)));
        stepHistory.update();
        message.setText(store.message(getString(R.string.get_up)));

        boolean motionAllowed = TrackingService.motionAllowed(this);
        TrackingService.State state = TrackingService.state();
        boolean running = state == TrackingService.State.RUNNING && motionAllowed;
        boolean starting = state == TrackingService.State.STARTING && motionAllowed;
        tracking.setVisibility(supportsSteps && !starting ? View.VISIBLE : View.GONE);
        tracking.setEnabled(!paused || state == TrackingService.State.STOPPED);
        tracking.setText(!motionAllowed ? R.string.allow_activity : paused ? R.string.walk_resume
                : running ? R.string.walk_pause : store.trackingFailed()
                ? R.string.retry_tracking : R.string.start_tracking);
        notifications.setVisibility(running && !paused && store.alertsEnabled()
                && !WalkNotifications.messagesEnabled(this, store) ? View.VISIBLE : View.GONE);
        if (!supportsSteps) status.setText(R.string.sensor_missing);
        else if (paused) status.setText(R.string.walk_paused);
        else if (running) status.setText(R.string.tracking_active);
        else if (starting) status.setText(R.string.tracking_starting);
        else if (!motionAllowed) status.setText(R.string.tracking_permission_hint);
        else if (store.trackingFailed()) status.setText(R.string.tracking_failed);
        else status.setText(null);
    }

    private void settings() {
        boolean alertsWereOn = store.alertsEnabled();
        boolean wasQuiet = store.quietAlerts();
        WalkSettings.show(this, store, () -> {
            if (!store.alertsEnabled()) WalkNotifications.clear(this);
            else if (wasQuiet != store.quietAlerts()) WalkNotifications.clearMessage(this);
            if (store.alertsEnabled() && !alertsWereOn && supportsSteps && !WalkNotifications.messagesEnabled(this, store))
                openNotificationSettings();
            StepWidget.refresh(this);
            render();
        });
    }

    private void toggleTracking() {
        if (!store.paused() && TrackingService.state() == TrackingService.State.RUNNING
                && TrackingService.motionAllowed(this)) {
            store.setPaused(true);
            stopService(new Intent(this, TrackingService.class));
            StepWidget.refresh(this);
            render();
        } else if (!TrackingService.motionAllowed(this)) {
            PermissionHelp.requestMotion(this, SETUP_PERMISSIONS, PermissionHelp.WALK_SETTINGS);
        } else {
            startFromButton();
        }
    }

    private void startFromButton() {
        beginTracking();
        render();
        // Walk alerts are optional. Never gate counting on permission to send alerts.
        if (store.alertsEnabled() && !WalkNotifications.messagesEnabled(this, store)
                && Build.VERSION.SDK_INT >= 33 && !store.preferences.getBoolean(ASKED_NOTIFICATIONS, false)
                && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            openNotificationSettings();
        }
    }

    @Override public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] results) {
        super.onRequestPermissionsResult(requestCode, permissions, results);
        if (sleep.onPermissionsResult(requestCode)) return;
        if (requestCode == SETUP_PERMISSIONS) {
            if (TrackingService.motionAllowed(this)) startFromButton();
            else PermissionHelp.motionDenied(this, PermissionHelp.WALK_SETTINGS);
        } else if (requestCode == NOTIFICATIONS_PERMISSION && !WalkNotifications.messagesEnabled(this, store)) {
            offerNotificationSettings();
        }
        render();
    }

    private void beginTracking() {
        if (store.paused()) {
            store.setPaused(false);
            StepWidget.refresh(this);
        }
        store.enableTracking();
        TrackingService.start(this);
    }

    private void openNotificationSettings() {
        if (Build.VERSION.SDK_INT >= 33
                && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
                && (!store.preferences.getBoolean(ASKED_NOTIFICATIONS, false)
                    || shouldShowRequestPermissionRationale(Manifest.permission.POST_NOTIFICATIONS))) {
            store.preferences.edit().putBoolean(ASKED_NOTIFICATIONS, true).apply();
            requestPermissions(new String[] { Manifest.permission.POST_NOTIFICATIONS }, NOTIFICATIONS_PERMISSION);
        } else {
            offerNotificationSettings();
        }
    }

    private void offerNotificationSettings() {
        boolean channel = getSystemService(NotificationManager.class).areNotificationsEnabled();
        Intent settings = new Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                .putExtra(Settings.EXTRA_APP_PACKAGE, getPackageName());
        if (channel) settings.setAction(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS)
                .putExtra(Settings.EXTRA_CHANNEL_ID, WalkNotifications.messageChannel(this, store));
        PermissionHelp.offer(this, "Walk alerts are off",
                channel ? "Turn on the walk messages channel to receive alerts."
                        : "Turn on notifications for YHWH Health to receive walk alerts.",
                () -> PermissionHelp.open(this, settings, -1));
    }
}
