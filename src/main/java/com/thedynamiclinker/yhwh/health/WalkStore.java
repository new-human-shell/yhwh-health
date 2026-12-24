package com.thedynamiclinker.yhwh.health;

import android.content.Context;
import android.content.SharedPreferences;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.LongFunction;

final class WalkStore {
    private static final String DAY = "day";
    private static final String STEPS = "steps";
    private static final String STEP_DAY_PREFIX = "steps.on.";
    private static final Object STEP_COUNTS = new Object();
    private static final String ACTIVE_DAY = "active_day";
    private static final String ACTIVE_MINUTE = "active_minute";
    private static final String ACTIVE_STEPS = "active_steps";
    private static final String PAUSED = "paused";
    private static final String ALERTS = "walk_alerts";
    private static final String ALERT_STARTS = "walk_alert_starts";
    private static final String QUIET_ALERTS = "walk_quiet_alerts";
    private static final String GOAL = "step_goal";
    private static final String MILES = "use_miles";
    private static final String STRIDE = "stride_cm";
    private static final String KCAL = "kcal_per_thousand";
    private static final String ENABLED = "enabled";
    private static final String FAILED = "failed";
    private static final String MESSAGE = "message";
    private static final String LEAVE_NEXT = "leave_next";
    private static final String GET_UP_COUNT = "get_up_count";
    private static final int DEFAULT_STRIDE_CM = 75;

    record Day(LocalDate date, int steps) {
        boolean recorded() { return steps >= 0; }
    }

    /** Estimated steps are part of the count, never additional steps. */
    record Minute(long epochMinute, int steps, int estimated) {
        Minute(long epochMinute, int steps) { this(epochMinute, steps, 0); }

        private static Minute better(Minute a, Minute b) {
            if (a.steps != b.steps) return a.steps > b.steps ? a : b;
            return a.estimated <= b.estimated ? a : b;
        }
    }

    final SharedPreferences preferences;
    private final LongFunction<SharedPreferences> minuteFiles;

    WalkStore(Context context) {
        this(context.getSharedPreferences("walking", Context.MODE_PRIVATE),
                day -> context.getSharedPreferences("walking_minutes_" + day, Context.MODE_PRIVATE));
    }

    WalkStore(SharedPreferences preferences) {
        this(preferences, day -> preferences);
    }

    WalkStore(SharedPreferences preferences, LongFunction<SharedPreferences> minuteFiles) {
        this.preferences = preferences;
        this.minuteFiles = minuteFiles;
        synchronized (STEP_COUNTS) {
            if (!preferences.contains(DAY)) return;
            long oldDay = preferences.getLong(DAY, Long.MIN_VALUE);
            int oldCount = preferences.getInt(STEPS, 0);
            SharedPreferences.Editor edit = preferences.edit().remove(DAY).remove(STEPS);
            if (oldCount > 0 && oldDay >= LocalDate.MIN.toEpochDay() && oldDay <= LocalDate.MAX.toEpochDay()) {
                String key = stepKey(oldDay);
                if (!preferences.contains(key)) edit.putInt(key, oldCount);
            }
            edit.apply();
        }
    }

    int stepsToday() {
        return preferences.getInt(stepKey(LocalDate.now().toEpochDay()), 0);
    }

    List<Day> recentDays(LocalDate through, int dayCount) {
        List<Day> days = new ArrayList<>(dayCount);
        synchronized (STEP_COUNTS) {
            for (int daysAgo = dayCount - 1; daysAgo >= 0; daysAgo--) {
                LocalDate day = through.minusDays(daysAgo);
                days.add(new Day(day, preferences.getInt(stepKey(day.toEpochDay()), -1)));
            }
        }
        return days;
    }

    List<Day> stepHistory() {
        List<Day> days = new ArrayList<>();
        for (Map.Entry<String, ?> entry : preferences.getAll().entrySet()) {
            if (!entry.getKey().startsWith(STEP_DAY_PREFIX) || !(entry.getValue() instanceof Integer count)) continue;
            try {
                long day = Long.parseLong(entry.getKey().substring(STEP_DAY_PREFIX.length()));
                if (count >= 0) days.add(new Day(LocalDate.ofEpochDay(day), count));
            } catch (java.time.DateTimeException | NumberFormatException ignored) {
                // History entries from this app always use a valid epoch day.
            }
        }
        days.sort(Comparator.comparing(Day::date).reversed());
        return days;
    }

    void addSteps(int steps, long lastStepMillis) {
        if (steps <= 0 || paused()) return;
        long day = Instant.ofEpochMilli(lastStepMillis).atZone(ZoneId.systemDefault())
                .toLocalDate().toEpochDay();
        // A counter batch has only one timestamp. Don't invent individual times for it.
        long minute = Math.floorDiv(lastStepMillis, 60_000L);
        String key = stepKey(day);
        synchronized (STEP_COUNTS) {
            int total = preferences.getInt(key, 0);
            int added = Math.min(steps, Integer.MAX_VALUE - total);
            if (added <= 0) return;
            long previousDay = preferences.getLong(ACTIVE_DAY, Long.MIN_VALUE);
            long previousMinute = preferences.getLong(ACTIVE_MINUTE, Long.MIN_VALUE);
            int count = preferences.getInt(ACTIVE_STEPS, 0);
            // Save the live minute with the daily total. Write the per-day archive only
            // when the minute changes, replacing an absolute count so a replay is harmless.
            if (day != previousDay || minute != previousMinute) {
                if (count > 0) {
                    minuteFiles.apply(previousDay).edit()
                            .putInt(minutePrefix(previousDay) + previousMinute, count).apply();
                }
                count = minuteFiles.apply(day).getInt(minutePrefix(day) + minute, 0);
            }
            preferences.edit().putInt(key, total + added)
                    .putLong(ACTIVE_DAY, day).putLong(ACTIVE_MINUTE, minute)
                    .putInt(ACTIVE_STEPS, count + added).apply();
        }
    }

    List<Minute> minutes(LocalDate date) {
        long day = date.toEpochDay();
        List<Minute> minutes;
        synchronized (STEP_COUNTS) {
            if (!preferences.contains(stepKey(day))) return new ArrayList<>();
            minutes = new ArrayList<>(readMinutes(day, minuteFiles.apply(day)).values());
        }
        minutes.sort(Comparator.comparingLong(Minute::epochMinute));
        return minutes;
    }

    private long activeMinute(long day) {
        return preferences.getLong(ACTIVE_DAY, Long.MIN_VALUE) == day
                ? preferences.getLong(ACTIVE_MINUTE, Long.MIN_VALUE) : Long.MIN_VALUE;
    }

    // Called under STEP_COUNTS. The live counter replaces any archived snapshot
    // of that minute, while the estimated portion remains in the archive.
    private Map<Long, Minute> readMinutes(long day, SharedPreferences archive) {
        String prefix = minutePrefix(day), estimates = estimatePrefix(day);
        Map<String, ?> values = archive.getAll();
        Map<Long, Minute> minutes = new HashMap<>();
        long active = activeMinute(day);
        for (Map.Entry<String, ?> entry : values.entrySet()) {
            if (!entry.getKey().startsWith(prefix) || !(entry.getValue() instanceof Integer count)
                    || count <= 0) continue;
            try {
                long minute = Long.parseLong(entry.getKey().substring(prefix.length()));
                if (minute != active) minutes.put(minute, sample(minute, count, values.get(estimates + minute)));
            } catch (NumberFormatException ignored) {
                // Keep the remaining minutes readable.
            }
        }
        if (active != Long.MIN_VALUE) {
            int count = preferences.getInt(ACTIVE_STEPS, 0);
            if (count > 0) minutes.put(active, sample(active, count, values.get(estimates + active)));
        }
        return minutes;
    }

    private static Minute sample(long minute, int count, Object estimate) {
        return new Minute(minute, count, estimate instanceof Integer n ? Math.max(0, Math.min(n, count)) : 0);
    }

    /** Call on a worker thread. Merge one date in a single archive edit, even on replay. */
    int importDay(LocalDate date, int total, List<Minute> samples) {
        if (total < 0) throw new IllegalArgumentException("Negative step total");
        long day = date.toEpochDay();
        String key = stepKey(day);
        Map<Long, Minute> incoming = new HashMap<>();
        for (Minute sample : samples) {
            if (sample.steps < 0 || sample.estimated < 0 || sample.estimated > sample.steps
                    || sample.epochMinute == Long.MIN_VALUE) throw new IllegalArgumentException("Invalid step minute");
            if (sample.steps > 0) incoming.merge(sample.epochMinute, sample, Minute::better);
        }
        synchronized (STEP_COUNTS) {
            int prior = preferences.getInt(key, 0);
            SharedPreferences archive = minuteFiles.apply(day);
            Map<Long, Minute> existing = readMinutes(day, archive);
            long timed = 0;
            for (Minute old : existing.values()) timed += old.steps;
            long active = activeMinute(day);
            SharedPreferences.Editor edit = archive.edit();
            SharedPreferences.Editor summary = preferences.edit();
            boolean changed = false;
            for (Minute sample : incoming.values()) {
                long minute = sample.epochMinute;
                Minute old = existing.get(minute);
                if (old != null && Minute.better(old, sample) == old) continue;
                timed += sample.steps - (old == null ? 0 : old.steps);
                edit.putInt(minutePrefix(day) + minute, sample.steps);
                if (sample.estimated > 0) edit.putInt(estimatePrefix(day) + minute, sample.estimated);
                else edit.remove(estimatePrefix(day) + minute);
                if (minute == active) summary.putInt(ACTIVE_STEPS, sample.steps);
                changed = true;
            }
            if (timed > Integer.MAX_VALUE) throw new IllegalArgumentException("Step total too large");
            // Untimed steps may overlap the backup. Preserve each daily floor
            // and sum only distinct minutes, never add whole-day totals.
            int merged = Math.max(Math.max(prior, total), (int) timed);
            if (changed) edit.apply();
            if (changed || prior != merged || !preferences.contains(key)) summary.putInt(key, merged).apply();
            return merged - prior;
        }
    }

    private static String minutePrefix(long day) { return "minute." + day + "."; }
    private static String estimatePrefix(long day) { return "estimated." + day + "."; }

    private static String stepKey(long day) { return STEP_DAY_PREFIX + day; }

    static double distance(int steps, boolean miles) {
        return distance(steps, DEFAULT_STRIDE_CM, miles);
    }

    private static double distance(long steps, int strideCm, boolean miles) {
        return steps * (strideCm / 100.0) / (miles ? 1_609.344 : 1_000.0);
    }

    double estimate(long steps) { return distance(steps, strideCm(), miles()); }

    boolean paused() { return preferences.getBoolean(PAUSED, false); }
    void setPaused(boolean paused) { preferences.edit().putBoolean(PAUSED, paused).apply(); }

    boolean alertsEnabled() { return preferences.getBoolean(ALERTS, true); }
    boolean alertStarts() { return preferences.getBoolean(ALERT_STARTS, false); }
    boolean quietAlerts() { return preferences.getBoolean(QUIET_ALERTS, true); }
    boolean shouldNotify(WalkingCadence.Line line) {
        return alertsEnabled() && (line == WalkingCadence.Line.FINISHED || alertStarts());
    }
    void setAlertPreferences(boolean enabled, boolean starts, boolean quiet) {
        preferences.edit().putBoolean(ALERTS, enabled).putBoolean(ALERT_STARTS, starts)
                .putBoolean(QUIET_ALERTS, quiet).apply();
    }
    void setAlertsEnabled(boolean enabled) { preferences.edit().putBoolean(ALERTS, enabled).apply(); }

    int goal() { return preferences.getInt(GOAL, 6_000); }
    void setGoal(int steps) {
        if (steps > 0) preferences.edit().putInt(GOAL, steps).apply();
    }

    boolean miles() {
        String country = Locale.getDefault().getCountry();
        return preferences.getBoolean(MILES, "US".equals(country) || "GB".equals(country));
    }
    void setMiles(boolean miles) { preferences.edit().putBoolean(MILES, miles).apply(); }

    int strideCm() { return preferences.getInt(STRIDE, DEFAULT_STRIDE_CM); }
    void setStrideCm(int stride) {
        if (stride > 0) preferences.edit().putInt(STRIDE, stride).apply();
    }

    int kcalPerThousand() { return preferences.getInt(KCAL, 0); }
    void setKcalPerThousand(int kcal) {
        if (kcal >= 0) preferences.edit().putInt(KCAL, kcal).apply();
    }

    boolean enabled() {
        return preferences.getBoolean(ENABLED, false);
    }

    void enableTracking() {
        if (!enabled()) preferences.edit().putBoolean(ENABLED, true).apply();
    }

    void markTrackingFailed() {
        preferences.edit().putBoolean(FAILED, true).apply();
    }

    void clearTrackingFailed() {
        if (trackingFailed()) preferences.edit().remove(FAILED).apply();
    }

    boolean trackingFailed() {
        return preferences.getBoolean(FAILED, false);
    }

    String message(String initial) {
        return preferences.getString(MESSAGE, initial);
    }

    String getUpMessage(String[] messages) {
        return messages[Math.floorMod(preferences.getInt(GET_UP_COUNT, 0), messages.length)];
    }

    void remember(String message, WalkingCadence.Line line) {
        SharedPreferences.Editor edit = preferences.edit().putString(MESSAGE, message);
        if (line == WalkingCadence.Line.GET_UP || line == WalkingCadence.Line.LEAVE_HOME) {
            edit.putBoolean(LEAVE_NEXT, line == WalkingCadence.Line.GET_UP);
        }
        if (line == WalkingCadence.Line.GET_UP) {
            edit.putInt(GET_UP_COUNT, preferences.getInt(GET_UP_COUNT, 0) + 1);
        }
        edit.apply();
    }

    WalkingCadence.Line nextIdleLine() {
        return preferences.getBoolean(LEAVE_NEXT, false)
                ? WalkingCadence.Line.LEAVE_HOME : WalkingCadence.Line.GET_UP;
    }
}
