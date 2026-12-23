package com.thedynamiclinker.yhwh.health;

import java.util.HashMap;
import java.util.List;
import org.junit.Test;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class SleepLogTest {
    @Test public void onlyStoresEstimatesAfterOptInAndKeepsTheCompleteVersion() {
        SleepLog history = new SleepLog(MemoryPreferences.create(new HashMap<>()));
        SleepLog.Session partial = new SleepLog.Session(100, 300, true);
        SleepLog.Session complete = new SleepLog.Session(110, 300, false);
        assertFalse(history.record(List.of(partial)));

        history.enable(200);
        assertFalse(history.record(List.of(new SleepLog.Session(100, 199, false))));
        assertTrue(history.record(List.of(partial, complete)));
        assertFalse(history.record(List.of(partial, complete)));
        assertEquals(List.of(complete), history.latest());
    }

    @Test public void disablingPreservesHistoryAndClearingRejectsReplayedEstimates() {
        SleepLog history = new SleepLog(MemoryPreferences.create(new HashMap<>()));
        history.enable(200);
        SleepLog.Session prior = new SleepLog.Session(100, 300, false);
        SleepLog.Session next = new SleepLog.Session(400, 500, false);
        assertTrue(history.record(List.of(prior)));
        history.disable();
        assertFalse(history.record(List.of(next)));
        assertEquals(List.of(prior), history.latest());

        history.enable(310);
        history.clear(450);
        assertTrue(history.latest().isEmpty());
        assertFalse(history.record(List.of(prior, new SleepLog.Session(350, 425, false))));
        assertTrue(history.record(List.of(next)));
        assertEquals(List.of(next), history.latest());
    }

    @Test public void keepsMoreThanNinetySessions() {
        SleepLog history = new SleepLog(MemoryPreferences.create(new HashMap<>()));
        history.enable(1);
        for (int i = 1; i <= 101; i++)
            history.record(List.of(new SleepLog.Session(i * 100, i * 100 + 90, false)));
        assertEquals(101, history.latest().size());
    }

    @Test public void restoreIsIdempotentAndDoesNotEnableTracking() {
        SleepLog history = new SleepLog(MemoryPreferences.create(new HashMap<>()));
        var session = new SleepLog.Session(100, 200, true);
        assertEquals(1, history.restore(List.of(session, session)));
        assertEquals(0, history.restore(List.of(session)));
        assertEquals(List.of(session), history.latest());
        assertFalse(history.enabled());
    }
}
