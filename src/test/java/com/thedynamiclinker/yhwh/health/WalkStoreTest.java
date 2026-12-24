package com.thedynamiclinker.yhwh.health;

import android.content.SharedPreferences;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TimeZone;
import org.junit.Test;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class WalkStoreTest {
    @Test public void walkAlertsDefaultToSilentSummariesAndKeepExistingOptOut() {
        Map<String, Object> persisted = new HashMap<>();
        WalkStore store = new WalkStore(MemoryPreferences.create(persisted));
        assertTrue(store.quietAlerts());
        assertFalse(store.shouldNotify(WalkingCadence.Line.LAND));
        assertTrue(store.shouldNotify(WalkingCadence.Line.FINISHED));

        persisted.put("walk_alerts", false);
        store = new WalkStore(MemoryPreferences.create(persisted));
        assertFalse(store.shouldNotify(WalkingCadence.Line.FINISHED));
        store.setAlertPreferences(true, true, false);
        WalkStore reopened = new WalkStore(store.preferences);
        assertFalse(reopened.quietAlerts());
        assertTrue(reopened.shouldNotify(WalkingCadence.Line.STARS));
        assertTrue(reopened.shouldNotify(WalkingCadence.Line.FINISHED));
    }

    @Test public void migratesTheLastSavedDayOnceAndAccumulatesNewSteps() {
        LocalDate previousDay = LocalDate.of(2026, 1, 1);
        Map<String, Object> persisted = new HashMap<>();
        persisted.put("day", previousDay.toEpochDay());
        persisted.put("steps", 1207);
        SharedPreferences preferences = MemoryPreferences.create(persisted);

        WalkStore store = new WalkStore(preferences);
        assertTrue(store.minutes(previousDay).isEmpty());
        store.addSteps(13, timestamp(previousDay));
        store.addSteps(227, timestamp(previousDay.plusDays(1)));
        WalkStore reopened = new WalkStore(preferences);
        assertEquals(List.of(new WalkStore.Day(previousDay.plusDays(1), 227), new WalkStore.Day(previousDay, 1220)),
            reopened.stepHistory());
        assertEquals(List.of(new WalkStore.Minute(timestamp(previousDay) / 60_000, 13)),
                reopened.minutes(previousDay));
    }

    @Test public void combinesBatchesWithinMinutesAndOnlyTouchesTheRequestedArchive() {
        LocalDate day = LocalDate.of(2026, 1, 1);
        long noon = timestamp(day);
        SharedPreferences summary = MemoryPreferences.create(new HashMap<>());
        Map<Long, SharedPreferences> files = new HashMap<>();
        WalkStore store = new WalkStore(summary, date ->
                files.computeIfAbsent(date, key -> MemoryPreferences.create(new HashMap<>())));
        store.addSteps(14, noon);
        store.addSteps(3, noon + 59_999);
        assertTrue(files.get(day.toEpochDay()).getAll().isEmpty());
        store.addSteps(9, noon + 60_000);
        store.addSteps(4, noon + 1_000);
        WalkStore reopened = new WalkStore(summary, files::get);
        List<WalkStore.Minute> expected = List.of(new WalkStore.Minute(noon / 60_000, 21),
                new WalkStore.Minute(noon / 60_000 + 1, 9));
        assertEquals(expected, reopened.minutes(day));
        assertEquals(30, reopened.stepHistory().get(0).steps());
        assertTrue(reopened.minutes(day.minusDays(1)).isEmpty());

        store.addSteps(8, timestamp(day.plusDays(1)));
        assertEquals(expected, reopened.minutes(day));
        assertEquals(8, reopened.minutes(day.plusDays(1)).get(0).steps());
        WalkStore summaryOnly = new WalkStore(summary, date -> { throw new AssertionError(date); });
        assertEquals(2, summaryOnly.stepHistory().size());
        assertEquals(30, summaryOnly.recentDays(day, 1).get(0).steps());
    }

    @Test public void importsPerMinuteMaximaPreservingLiveCountsAndEstimateFlagsAcrossRestarts() {
        LocalDate day = LocalDate.of(2025, 5, 7);
        long t = timestamp(day), m = t / 60_000;
        SharedPreferences summary = MemoryPreferences.create(new HashMap<>());
        SharedPreferences archive = MemoryPreferences.create(new HashMap<>());
        WalkStore store = new WalkStore(summary, ignored -> archive);
        store.addSteps(9, t);
        store.addSteps(4, t + 60_000);
        List<WalkStore.Minute> backup = List.of(new WalkStore.Minute(m, 6, 6),
                new WalkStore.Minute(m + 1, 8, 8), new WalkStore.Minute(m + 2, 5, 5),
                new WalkStore.Minute(m + 2, 5), new WalkStore.Minute(m + 2, 3));
        assertEquals(9, store.importDay(day, 19, backup));
        assertEquals(0, store.importDay(day, 19, backup));
        assertEquals(List.of(new WalkStore.Minute(m, 9), new WalkStore.Minute(m + 1, 8, 8),
                new WalkStore.Minute(m + 2, 5)), store.minutes(day));

        WalkStore reopened = new WalkStore(summary, ignored -> archive);
        reopened.addSteps(3, t + 60_000);
        reopened.addSteps(1, t + 120_000);
        reopened.addSteps(2, t + 60_000);
        assertEquals(0, reopened.importDay(day, 19, backup));
        assertEquals(List.of(new WalkStore.Day(day, 28)), reopened.stepHistory());
        assertEquals(List.of(new WalkStore.Minute(m, 9), new WalkStore.Minute(m + 1, 13, 8),
                new WalkStore.Minute(m + 2, 6)), reopened.minutes(day));
        assertEquals(0, reopened.importDay(day, 13, List.of(new WalkStore.Minute(m + 1, 13))));
        assertEquals(new WalkStore.Minute(m + 1, 13), reopened.minutes(day).get(1));
        reopened.addSteps(4, t);
        assertEquals(new WalkStore.Minute(m + 1, 13), reopened.minutes(day).get(1));
    }

    @Test public void importPreservesUntimedFloorsAndDoesNotDisturbAnotherDaysActiveMinute() {
        LocalDate day = LocalDate.of(2025, 5, 7), later = day.plusDays(1);
        long m = timestamp(day) / 60_000;
        Map<String, Object> legacy = new HashMap<>();
        legacy.put("steps.on." + day.toEpochDay(), 100);
        WalkStore store = new WalkStore(MemoryPreferences.create(legacy));
        store.addSteps(7, timestamp(later));
        assertEquals(0, store.importDay(day, 90, List.of(new WalkStore.Minute(m, 75, 60))));
        assertEquals(15, store.importDay(day, 115, List.of()));
        assertEquals(5, store.importDay(day, 45, List.of(new WalkStore.Minute(m + 1, 45))));
        assertEquals(0, store.importDay(day, 115, List.of(new WalkStore.Minute(m, 75, 75))));
        store.addSteps(4, timestamp(later));
        assertEquals(List.of(new WalkStore.Day(later, 11), new WalkStore.Day(day, 120)), store.stepHistory());
        assertEquals(List.of(new WalkStore.Minute(m, 75, 60), new WalkStore.Minute(m + 1, 45)), store.minutes(day));
        assertEquals(List.of(new WalkStore.Minute(timestamp(later) / 60_000, 11)), store.minutes(later));
    }

    @Test public void invalidAndOverflowingImportsLeaveExistingCountsUntouched() {
        LocalDate day = LocalDate.of(2025, 5, 7);
        long m = timestamp(day) / 60_000;
        WalkStore store = new WalkStore(MemoryPreferences.create(new HashMap<>()));
        store.addSteps(10, timestamp(day));
        for (WalkStore.Minute bad : List.of(new WalkStore.Minute(m + 1, 7, 8),
                new WalkStore.Minute(m + 1, Integer.MAX_VALUE))) {
            try {
                store.importDay(day, 20, List.of(new WalkStore.Minute(m, 20), bad));
                throw new AssertionError("Expected invalid data to be rejected");
            } catch (IllegalArgumentException expected) {
                assertEquals(List.of(new WalkStore.Minute(m, 10)), store.minutes(day));
                assertEquals(List.of(new WalkStore.Day(day, 10)), store.stepHistory());
            }
        }
    }

    @Test public void preservesBothOccurrencesOfTheRepeatedHourAndTheRecordingDateAfterTravel() {
        TimeZone original = TimeZone.getDefault();
        try {
            TimeZone.setDefault(TimeZone.getTimeZone("America/New_York"));
            LocalDate day = LocalDate.of(2026, 11, 1);
            long first = day.atTime(1, 30).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli();
            long second = first + 3_600_000L;
            WalkStore store = new WalkStore(MemoryPreferences.create(new HashMap<>()));
            store.addSteps(5, first);
            store.addSteps(7, second);
            TimeZone.setDefault(TimeZone.getTimeZone("America/Los_Angeles"));
            assertEquals(List.of(new WalkStore.Minute(first / 60_000, 5), new WalkStore.Minute(second / 60_000, 7)),
                    store.minutes(day));
            assertTrue(store.minutes(day.minusDays(1)).isEmpty());
            assertEquals(List.of(new WalkStore.Day(day, 12)), store.stepHistory());
        } finally {
            TimeZone.setDefault(original);
        }
    }

    @Test public void persistsPauseAlertsGoalsAndDistancePreferences() {
        SharedPreferences preferences = MemoryPreferences.create(new HashMap<>());
        WalkStore store = new WalkStore(preferences);
        assertFalse(store.paused());
        assertTrue(store.alertsEnabled());
        assertEquals(6_000, store.goal());
        assertEquals(75, store.strideCm());
        store.setPaused(true);
        store.setAlertsEnabled(false);
        store.setGoal(12_000);
        store.setStrideCm(80);
        store.setMiles(false);
        WalkStore reopened = new WalkStore(preferences);
        assertTrue(reopened.paused());
        assertFalse(reopened.alertsEnabled());
        assertEquals(12_000, reopened.goal());
        assertEquals(80, reopened.strideCm());
        assertFalse(reopened.miles());
        assertEquals(0.8, reopened.estimate(1_000), 0.000001);
        reopened.setMiles(true);
        assertEquals(800.0 / 1_609.344, reopened.estimate(1_000), 0.000001);
        reopened.addSteps(8, timestamp(LocalDate.now()));
        assertTrue(reopened.stepHistory().isEmpty());
        reopened.setPaused(false);
        reopened.addSteps(8, timestamp(LocalDate.now()));
        assertEquals(8, reopened.stepsToday());
    }

    @Test public void storesOutOfOrderSensorBatchesUnderTheirLocalDays() {
        LocalDate day = LocalDate.now();
        WalkStore store = new WalkStore(MemoryPreferences.create(new HashMap<>()));
        store.addSteps(32, timestamp(day));
        store.addSteps(17, timestamp(day.minusDays(2)));
        store.addSteps(5, timestamp(day));
        store.addSteps(0, timestamp(day.minusDays(1)));

        assertEquals(37, store.stepsToday());
        assertEquals(List.of(new WalkStore.Day(day.minusDays(2), 17),
            new WalkStore.Day(day.minusDays(1), -1), new WalkStore.Day(day, 37)), store.recentDays(day, 3));
    }

    @Test public void rotatesGetUpMessagesAcrossRestartsAndOtherReminders() {
        SharedPreferences preferences = MemoryPreferences.create(new HashMap<>());
        WalkStore store = new WalkStore(preferences);
        String[] messages = { "Get up.", "We gotta start somewhere." };

        assertEquals(messages[0], store.getUpMessage(messages));
        store.remember(messages[0], WalkingCadence.Line.GET_UP);
        assertEquals(WalkingCadence.Line.LEAVE_HOME, store.nextIdleLine());
        store.remember("Leave home.", WalkingCadence.Line.LEAVE_HOME);
        store.remember("Look at the stars.", WalkingCadence.Line.STARS);

        WalkStore reopened = new WalkStore(preferences);
        assertEquals(WalkingCadence.Line.GET_UP, reopened.nextIdleLine());
        assertEquals(messages[1], reopened.getUpMessage(messages));
        reopened.remember(messages[1], WalkingCadence.Line.GET_UP);
        assertEquals(messages[1], reopened.message(""));
        assertEquals(messages[0], reopened.getUpMessage(messages));
    }

    private static long timestamp(LocalDate day) {
        return day.atTime(12, 0).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli();
    }
}
