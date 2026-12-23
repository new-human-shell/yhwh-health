package com.thedynamiclinker.yhwh.health;

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import org.junit.Test;
import static org.junit.Assert.*;

public class ActivityLogTest {
    private static final ZoneId ZONE = ZoneId.of("America/New_York");
    private static final LocalDate DATE = LocalDate.of(2026, 11, 1);
    private static final long START = DATE.atStartOfDay(ZONE).toInstant().toEpochMilli();
    private static final long MIN = 60_000;

    @Test public void splitAtMidnightMergeOverlapsAndKeepPartialFlag() {
        ActivityLog log = new ActivityLog(List.of(), List.of(
            new SleepLog.Session(START - 35 * MIN, START + 90 * MIN, false),
            new SleepLog.Session(START + 80 * MIN, START + 120 * MIN, true)), ZONE, 6000);
        ActivityLog.Total total = log.total(DATE.minusDays(1), DATE.plusDays(1));
        assertEquals(155 * MIN, total.sleep());
        assertEquals(2, total.sleepDays());
        assertTrue(total.incomplete());
        assertEquals(35 * MIN, log.total(DATE.minusDays(1), DATE).sleep());
        assertEquals(120 * MIN, log.detail(DATE, List.of()).sleep(0, 200));
    }

    @Test public void noInventedTimestampsAndSeparateRepeatedHours() {
        ActivityLog log = new ActivityLog(List.of(new WalkStore.Day(DATE, 100)), List.of(), ZONE, 75);
        long minute = START / MIN;
        ActivityLog.Detail day = log.detail(DATE, List.of(new WalkStore.Minute(minute + 60, 12),
            new WalkStore.Minute(minute + 61, 5), new WalkStore.Minute(minute + 120, 7)));
        assertEquals(1500, day.minutes);
        assertEquals(17, day.steps(60, 120));
        assertEquals(7, day.steps(120, 180));
        assertEquals(24, day.clockWindow(60, 120).steps());
        assertEquals(60, day.wallMinute(120));
        assertEquals(76, day.untimed);
        assertEquals(2, day.walks().size());
        assertEquals(1, log.total(DATE, DATE.plusDays(1)).goals());
        ActivityLog.Detail spring = log.detail(LocalDate.of(2026, 3, 8), List.of());
        assertEquals(1380, spring.minutes);
        assertEquals(-1, spring.clockWindow(120, 180).first());
        assertEquals(180, spring.wallMinute(120));
    }

    @Test public void minuteBoundaryAndSubminuteSleepAreExact() {
        ActivityLog log = new ActivityLog(List.of(), List.of(
            new SleepLog.Session(START + 55_000, START + 65_000, false)), ZONE, 10);
        ActivityLog.Detail detail = log.detail(DATE, List.of());
        assertEquals(5_000, detail.sleep(0, 1));
        assertEquals(5_000, detail.sleep(1, 2));
        assertEquals(0, detail.sleep(2, 3));
    }

    @Test public void estimatedTimesAreNotDetectedWalks() {
        long t = START / MIN;
        ActivityLog log = new ActivityLog(List.of(new WalkStore.Day(DATE, 101)), List.of(), ZONE, 40);
        ActivityLog.Detail d = log.detail(DATE, List.of(new WalkStore.Minute(t, 25, 25),
            new WalkStore.Minute(t + 1, 26, 25), new WalkStore.Minute(t + 2, 50, 50)));
        assertEquals(101, d.steps(0, 3));
        assertEquals(100, d.estimated(0, 3));
        assertEquals(1, d.measured(0, 3));
        assertEquals(List.of(new ActivityLog.Span(START + MIN, START + 2 * MIN, false)), d.walks());
    }
}
