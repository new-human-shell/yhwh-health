package com.thedynamiclinker.yhwh.health;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/** A snapshot of the two logs. All ranges are half open, including midnight. */
final class ActivityLog {
    static final long MINUTE = 60_000L;
    record Span(long from, long until, boolean incomplete) {}
    record Total(long steps, long sleep, int stepDays, int sleepDays, int goals, boolean incomplete) {}
    private final TreeMap<LocalDate, Integer> steps = new TreeMap<>();
    private final TreeMap<LocalDate, List<Span>> nights = new TreeMap<>();
    final ZoneId zone;
    final int goal;

    ActivityLog(List<WalkStore.Day> days, List<SleepLog.Session> sessions, ZoneId zone, int goal) {
        this.zone = zone;
        this.goal = goal;
        for (WalkStore.Day day : days) if (day.recorded()) steps.put(day.date(), day.steps());
        List<SleepLog.Session> ordered = new ArrayList<>(sessions);
        ordered.sort(Comparator.comparingLong(SleepLog.Session::startMillis));
        for (SleepLog.Session session : ordered) {
            if (!session.valid()) continue;
            long start = session.startMillis();
            while (start < session.endMillis()) {
                LocalDate date = Instant.ofEpochMilli(start).atZone(zone).toLocalDate();
                long end = Math.min(session.endMillis(), midnight(date.plusDays(1)));
                List<Span> slices = nights.computeIfAbsent(date, ignored -> new ArrayList<>());
                // Sleep estimates can overlap following a correction. Count their union.
                Span next = new Span(start, end, session.incomplete());
                if (!slices.isEmpty() && slices.get(slices.size() - 1).until() >= start) {
                    Span last = slices.remove(slices.size() - 1);
                    next = new Span(last.from(), Math.max(end, last.until()),
                        last.incomplete() || session.incomplete());
                }
                slices.add(next);
                start = end;
            }
        }
    }

    LocalDate earliest(LocalDate fallback) {
        if (!steps.isEmpty() && steps.firstKey().isBefore(fallback)) fallback = steps.firstKey();
        if (!nights.isEmpty() && nights.firstKey().isBefore(fallback)) fallback = nights.firstKey();
        return fallback;
    }

    long midnight(LocalDate date) { return date.atStartOfDay(zone).toInstant().toEpochMilli(); }

    Total total(LocalDate start, LocalDate end) {
        long count = 0, sleep = 0;
        int goals = 0;
        boolean partial = false;
        Map<LocalDate, Integer> recorded = steps.subMap(start, true, end, false);
        Map<LocalDate, List<Span>> sleeping = nights.subMap(start, true, end, false);
        for (int n : recorded.values()) {
            count += n;
            if (n >= goal) goals++;
        }
        for (List<Span> spans : sleeping.values()) {
            for (Span span : spans) {
                sleep += span.until() - span.from();
                partial |= span.incomplete();
            }
        }
        return new Total(count, sleep, recorded.size(), sleeping.size(), goals, partial);
    }

    Detail detail(LocalDate date, List<WalkStore.Minute> readings) {
        return new Detail(zone, date, midnight(date), midnight(date.plusDays(1)), steps.getOrDefault(date, 0),
            readings, nights.getOrDefault(date, java.util.Collections.emptyList()));
    }

    // Elastic days keep the two 01:00 hours separate when clocks go back.
    static final class Detail {
        final LocalDate date;
        final long start, end, untimed;
        final List<Span> sleep;
        final int minutes;
        private final long[] stepTotals, asleep, estimates;

        // Week rows share wall-clock ticks. Day charts instead use elapsed time.
        private final int[] wall;
        Detail(ZoneId zone, LocalDate date, long start, long end, int total, List<WalkStore.Minute> readings, List<Span> sleep) {
            this.date = date;
            this.start = start;
            this.end = end;
            this.sleep = sleep;
            minutes = (int) ((end - start) / MINUTE);
            wall = minutes == 1440 ? null : new int[minutes];
            stepTotals = new long[minutes + 1];
            asleep = new long[minutes + 1];
            estimates = new long[minutes + 1];
            for (WalkStore.Minute sample : readings) {
                long index = sample.epochMinute() - Math.floorDiv(start, MINUTE);
                if (index >= 0 && index < minutes) {
                    stepTotals[(int) index + 1] += sample.steps();
                    estimates[(int) index + 1] += sample.estimated();
                }
            }
            for (int i = 0; i < minutes; i++) {
                long left = time(i), right = time(i + 1);
                if (wall != null) wall[i] = Instant.ofEpochMilli(left).atZone(zone).toLocalTime().toSecondOfDay() / 60;
                for (Span span : sleep) {
                    asleep[i + 1] += Math.max(0, Math.min(span.until(), right) - Math.max(span.from(), left));
                }
                stepTotals[i + 1] += stepTotals[i];
                estimates[i + 1] += estimates[i];
                asleep[i + 1] += asleep[i];
            }
            untimed = Math.max(0, total - stepTotals[minutes]);
        }

        int wallMinute(int index) { return wall == null ? index : wall[index]; }
        record Window(int first, int last, long steps, long sleep) {}
        Window clockWindow(int from, int until) {
            if (wall == null) return new Window(from, until, steps(from, until), sleep(from, until));
            int first = -1, last = -1;
            long count = 0, asleep = 0;
            for (int i = 0; i < minutes; i++) {
                if (wall[i] < from || wall[i] >= until) continue;
                if (first < 0) first = i;
                last = i + 1;
                count += steps(i, i + 1);
                asleep += sleep(i, i + 1);
            }
            return new Window(first, last, count, asleep);
        }

        long time(int index) { return start + index * MINUTE; }
        long steps(int first, int last) { return stepTotals[last] - stepTotals[first]; }
        long estimated(int first, int last) { return estimates[last] - estimates[first]; }
        long measured(int first, int last) { return steps(first, last) - estimated(first, last); }
        long sleep(int first, int last) { return asleep[last] - asleep[first]; }

        List<Span> walks() {
            List<Span> result = new ArrayList<>();
            int i = 0;
            while (i < minutes) {
                if (measured(i, i + 1) == 0) { i++; continue; }
                int first = i++;
                while (i < minutes && measured(i, i + 1) != 0) i++;
                result.add(new Span(time(first), time(i), false));
            }
            return result;
        }
    }
}
