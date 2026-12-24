package com.thedynamiclinker.yhwh.health;

import android.annotation.TargetApi;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.health.connect.AggregateRecordsGroupedByDurationResponse;
import android.health.connect.AggregateRecordsGroupedByPeriodResponse;
import android.health.connect.AggregateRecordsRequest;
import android.health.connect.HealthConnectException;
import android.health.connect.HealthConnectManager;
import android.health.connect.HealthPermissions;
import android.health.connect.LocalTimeRangeFilter;
import android.health.connect.TimeInstantRangeFilter;
import android.health.connect.TimeRangeFilter;
import android.health.connect.datatypes.DataOrigin;
import android.os.OutcomeReceiver;
import android.os.Build;
import android.os.Bundle;
import android.os.ext.SdkExtensions;
import android.widget.Toast;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.Period;
import java.time.ZoneId;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.Consumer;

import static android.health.connect.datatypes.StepsRecord.STEPS_COUNT_TOTAL;

/** Optional foreground-only history source. Never feeds the phone's counter or alerts. */
@TargetApi(34)
final class ConnectedSteps {
    private static final int REQUEST = 417, REQUEST_HISTORY = 418;
    private static final String STEPS = HealthPermissions.READ_STEPS;
    private static final String HISTORY = "android.permission.health.READ_HEALTH_DATA_HISTORY";
    private final Activity activity;
    private final Runnable changed;
    private final HealthConnectManager manager;
    private final Set<String> origins = new TreeSet<>();
    private final List<WalkStore.Day> days = new ArrayList<>();
    private final Map<LocalDate, List<WalkStore.Minute>> detail = new HashMap<>();
    private final ArrayDeque<LocalDate> waiting = new ArrayDeque<>();
    private boolean active, visible, loading;
    private int generation;
    private String origin, error;

    ConnectedSteps(Activity activity, Runnable changed) {
        this.activity = activity;
        this.changed = changed;
        manager = activity.getSystemService(HealthConnectManager.class);
    }

    boolean active() { return active; }

    void save(Bundle state) {
        state.putBoolean("connectedSteps", active);
        state.putString("stepOrigin", origin);
    }

    void restore(Bundle state) {
        active = manager != null && state.getBoolean("connectedSteps") && granted(STEPS);
        if (active) origin = state.getString("stepOrigin");
    }

    private static boolean canShowOrigins() {
        return Build.VERSION.SDK_INT >= 35 || SdkExtensions.getExtensionVersion(34) >= 10;
    }

    String label() { return !active ? "This phone" : origin == null ? "Health Connect" : appName(origin); }
    List<WalkStore.Day> days() { return Collections.unmodifiableList(days); }

    String status() {
        if (!active) return "";
        if (error != null) return error;
        if (loading) return "Reading Health Connect…";
        if (!waiting.isEmpty()) return "Loading minute estimates…";
        String range = granted(HISTORY) ? "" : " · Last 30 days";
        return (days.isEmpty() ? "No shared steps" : "Health Connect · Estimated times") + range;
    }

    private boolean granted(String permission) {
        return activity.checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED;
    }

    private boolean supportsHistory() {
        try {
            activity.getPackageManager().getPermissionInfo(HISTORY, 0);
            return true;
        } catch (PackageManager.NameNotFoundException unavailable) {
            return false;
        }
    }

    private String appName(String packageName) {
        PackageManager pm = activity.getPackageManager();
        try {
            return pm.getApplicationLabel(pm.getApplicationInfo(packageName, 0)).toString();
        } catch (PackageManager.NameNotFoundException unavailable) {
            return packageName;
        }
    }

    void choose() {
        if (manager == null) {
            Toast.makeText(activity, "Health Connect is unavailable on this device.", Toast.LENGTH_LONG).show();
            return;
        }
        List<String> sources = new ArrayList<>(origins);
        List<String> options = new ArrayList<>();
        options.add("This phone");
        options.add("Health Connect · All sources");
        for (String source : sources) options.add(appName(source));
        if (granted(STEPS) && supportsHistory() && !granted(HISTORY)) {
            options.add("Allow older Health Connect history…");
        }
        new AlertDialog.Builder(activity)
                .setTitle("Step source")
                .setItems(options.toArray(new String[0]), (dialog, index) -> {
                    if (index == 0) select(false, null);
                    else if (index >= sources.size() + 2) request(true);
                    else if (!granted(STEPS)) request(false);
                    else select(true, index == 1 ? null : sources.get(index - 2));
                })
                .setNeutralButton("Permissions", (dialog, which) -> permissions())
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    private void permissions() {
        try {
            activity.startActivity(new Intent(HealthConnectManager.ACTION_MANAGE_HEALTH_PERMISSIONS)
                    .putExtra(Intent.EXTRA_PACKAGE_NAME, activity.getPackageName()));
        } catch (ActivityNotFoundException | SecurityException unavailable) {
            Toast.makeText(activity, "Open Health Connect in Android settings.", Toast.LENGTH_LONG).show();
        }
    }

    private void request(boolean history) {
        new AlertDialog.Builder(activity)
                .setTitle(history ? "Read older step history?" : "Show Health Connect steps?")
                .setMessage(history
                        ? "Include steps from before the last 30 days. Only step counts and their sources are read."
                        : "View the last 30 days of steps shared by your phone and watch apps. "
                          + "These replace the phone counter in History only. They stay in memory "
                          + "on this phone and never change your saved steps.")
                .setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton("Continue", (dialog, which) -> activity.requestPermissions(
                        new String[]{history ? HISTORY : STEPS}, history ? REQUEST_HISTORY : REQUEST))
                .show();
    }

    boolean onRequestPermissionsResult(int code) {
        if (code != REQUEST && code != REQUEST_HISTORY) return false;
        if (granted(STEPS) && (code != REQUEST_HISTORY || granted(HISTORY))) {
            select(true, code == REQUEST_HISTORY ? origin : null);
        } else {
            boolean onlyHistory = code == REQUEST_HISTORY && granted(STEPS);
            PermissionHelp.offer(activity, onlyHistory ? "Older steps unavailable" : "Step access is off",
                    onlyHistory ? "Allow older health data in Health Connect settings to include earlier steps."
                            : "Allow Steps in Health Connect settings to view shared steps. You can keep using this phone’s history.",
                    this::permissions);
        }
        return true;
    }

    void start() {
        visible = true;
        if (active) select(granted(STEPS), origin);
    }

    void stop() {
        visible = false;
        clear();
        origins.clear();
    }

    private void clear() {
        generation++;
        loading = false;
        days.clear();
        detail.clear();
        waiting.clear();
        error = null;
    }

    private void select(boolean connected, String source) {
        clear();
        active = connected;
        origin = active ? source : null;
        if (origin == null) origins.clear();
        if (!visible) return;
        loading = active;
        changed.run();
        if (!active) return;
        LocalDate end = LocalDate.now().plusDays(1);
        if (!granted(HISTORY)) {
            readDays(end.minusDays(30), end, this::ready);
            return;
        }
        // Discover populated years first. A single multi-decade minute or day
        // request can exceed the platform's IPC limit even for sparse data.
        periods(LocalDate.of(1970, 1, 1), end, Period.ofYears(1), rows -> {
            ArrayDeque<LocalDate> years = new ArrayDeque<>();
            for (var row : rows) {
                if (row.get(STEPS_COUNT_TOTAL) != null) years.addFirst(row.getStartTime().toLocalDate());
            }
            readYears(years, end);
        });
    }

    private void readYears(ArrayDeque<LocalDate> years, LocalDate end) {
        LocalDate first = years.poll();
        if (first == null) { ready(); return; }
        LocalDate until = first.plusYears(1);
        readDays(first, until.isBefore(end) ? until : end, () -> readYears(years, end));
    }

    private void ready() {
        days.sort(Comparator.comparing(WalkStore.Day::date).reversed());
        loading = false;
        changed.run();
    }

    private void readDays(LocalDate start, LocalDate end, Runnable done) {
        periods(start, end, Period.ofDays(1), rows -> {
            for (var row : rows) {
                Long count = row.get(STEPS_COUNT_TOTAL);
                if (count == null || count < 0 || count > Integer.MAX_VALUE) continue;
                if (canShowOrigins()) {
                    for (DataOrigin source : row.getDataOrigins(STEPS_COUNT_TOTAL)) origins.add(source.getPackageName());
                }
                days.add(new WalkStore.Day(row.getStartTime().toLocalDate(), count.intValue()));
            }
            done.run();
        });
    }

    private AggregateRecordsRequest<Long> query(TimeRangeFilter range) {
        var builder = new AggregateRecordsRequest.Builder<Long>(range).addAggregationType(STEPS_COUNT_TOTAL);
        if (origin != null) builder.addDataOriginsFilter(new DataOrigin.Builder().setPackageName(origin).build());
        return builder.build();
    }

    private void periods(LocalDate start, LocalDate end, Period bucket,
                         Consumer<List<AggregateRecordsGroupedByPeriodResponse<Long>>> result) {
        var range = new LocalTimeRangeFilter.Builder().setStartTime(start.atStartOfDay())
                .setEndTime(end.atStartOfDay()).build();
        try {
            manager.aggregateGroupByPeriod(query(range), bucket, activity.getMainExecutor(), receive(result));
        } catch (RuntimeException exception) {
            failed();
        }
    }

    List<WalkStore.Minute> minutes(LocalDate date) {
        if (!visible || !active || loading || error != null) return Collections.emptyList();
        if (!detail.containsKey(date) && days.stream().anyMatch(day -> day.date().equals(date) && day.steps() > 0)) {
            detail.put(date, Collections.emptyList());
            waiting.add(date);
            if (waiting.size() == 1) {
                int request = generation;
                activity.getMainExecutor().execute(() -> {
                    if (request == generation) readNext();
                });
            }
        }
        return detail.getOrDefault(date, Collections.emptyList());
    }

    private void readNext() {
        LocalDate date = waiting.peek();
        if (!visible || date == null) return;
        ZoneId zone = ZoneId.systemDefault();
        Instant start = date.atStartOfDay(zone).toInstant();
        Instant end = date.plusDays(1).atStartOfDay(zone).toInstant();
        readMinutes(start, end, new ArrayList<>());
    }

    private void readMinutes(Instant start, Instant end, List<WalkStore.Minute> samples) {
        // Split the actual local day into bounded batches, retaining both fall-back hours.
        Instant limit = start.plus(Duration.ofHours(13));
        Instant until = limit.isBefore(end) ? limit : end;
        var range = new TimeInstantRangeFilter.Builder().setStartTime(start).setEndTime(until).build();
        Consumer<List<AggregateRecordsGroupedByDurationResponse<Long>>> result = rows -> {
            for (var row : rows) {
                Long count = row.get(STEPS_COUNT_TOTAL);
                if (count == null || count <= 0 || count > Integer.MAX_VALUE) continue;
                if (canShowOrigins()) {
                    for (DataOrigin source : row.getDataOrigins(STEPS_COUNT_TOTAL)) origins.add(source.getPackageName());
                }
                samples.add(new WalkStore.Minute(Math.floorDiv(row.getStartTime().getEpochSecond(), 60L),
                        count.intValue()));
            }
            if (until.isBefore(end)) {
                readMinutes(until, end, samples);
            } else {
                detail.put(waiting.remove(), samples);
                readNext();
                changed.run();
            }
        };
        try {
            manager.aggregateGroupByDuration(query(range), Duration.ofMinutes(1),
                    activity.getMainExecutor(), receive(result));
        } catch (RuntimeException exception) {
            failed();
        }
    }

    private <T> OutcomeReceiver<T, HealthConnectException> receive(Consumer<T> result) {
        int request = generation;
        return new OutcomeReceiver<>() {
            @Override public void onResult(T value) {
                if (visible && request == generation) {
                    try { result.accept(value); }
                    catch (RuntimeException unavailable) { failed(); }
                }
            }
            @Override public void onError(HealthConnectException exception) {
                if (visible && request == generation) failed();
            }
        };
    }

    private void failed() {
        loading = false;
        waiting.clear();
        error = "Health Connect could not finish reading. Choose Source to retry or check permissions.";
        changed.run();
    }
}
