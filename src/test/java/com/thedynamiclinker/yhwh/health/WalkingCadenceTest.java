package com.thedynamiclinker.yhwh.health;

import static com.thedynamiclinker.yhwh.health.WalkingCadence.Line.FINISHED;
import static com.thedynamiclinker.yhwh.health.WalkingCadence.Line.LAND;
import static com.thedynamiclinker.yhwh.health.WalkingCadence.Line.STARS;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import org.junit.Test;

public class WalkingCadenceTest {
    private final WalkingCadence cadence = new WalkingCadence();

    @Test public void countsNewStepsAfterTheHardwareBaselineAndRebasesAfterReset() {
        assertEquals(0, cadence.counterDelta(650));
        assertEquals(8, cadence.counterDelta(658));
        assertEquals(0, cadence.counterDelta(658));
        assertEquals(0, cadence.counterDelta(2));
        assertEquals(3, cadence.counterDelta(5));
    }

    @Test public void ignoresShortErrandsSingleBatchesAndLongIdlePeriods() {
        assertNull(cadence.onSteps(100, 0, 0, 14));
        assertNull(cadence.onSteps(15, 44_000, 44_000, 14));
        assertNull(cadence.onSteps(5, 90_000, 90_000, 14));
        assertNull(cadence.onSteps(10, 120_000, 120_000, 14));
        assertNull(cadence.finishIfIdle(3_600_000));
        assertEquals(-1, cadence.checkAt());
    }

    @Test public void requiresSixtyStepsWithinTwoMinutes() {
        for (int i = 0; i <= 10; i++) {
            assertNull(cadence.onSteps(10, i * 30_000L, i * 30_000L, 15));
        }
        assertEquals(new WalkingCadence.Notice(LAND, 60, 100_000),
                cadence.onSteps(20, 310_000, 310_000, 15));
    }

    @Test public void startsOnceAndSummarizesAfterTheLastStepWithoutCountingTheIdleTimeout() {
        assertNull(cadence.onSteps(30, 0, 0, 19));
        assertEquals(new WalkingCadence.Notice(LAND, 60, 45_000),
                cadence.onSteps(30, 45_000, 45_000, 19));
        assertEquals(225_000, cadence.checkAt());
        assertNull(cadence.onSteps(120, 120_000, 120_000, 20));
        assertNull(cadence.finishIfIdle(225_000));
        assertNull(cadence.onSteps(10, 245_000, 245_000, 20));
        assertEquals(425_000, cadence.checkAt());
        assertNull(cadence.finishIfIdle(424_999));
        assertEquals(new WalkingCadence.Notice(FINISHED, 190, 245_000), cadence.finishIfIdle(425_000));
        assertEquals(-1, cadence.checkAt());
        assertNull(cadence.finishIfIdle(4_000_000));
    }

    @Test public void preservesFirstStepsOfNextWalkIfTheAlarmIsLate() {
        assertNull(cadence.onSteps(35, 0, 0, 20));
        assertEquals(STARS, cadence.onSteps(35, 45_000, 45_000, 20).line());
        assertEquals(new WalkingCadence.Notice(FINISHED, 70, 45_000),
                cadence.onSteps(25, 230_000, 230_000, 20));
        assertNull(cadence.finishIfIdle(240_000));
        assertEquals(new WalkingCadence.Notice(STARS, 60, 45_000),
                cadence.onSteps(35, 275_000, 275_000, 20));
    }

    @Test public void avoidsReplayingStaleBatchesAndLongOverdueSummaries() {
        assertNull(cadence.onSteps(50, 1_000, 120_000, 2));
        assertNull(cadence.onSteps(50, 46_000, 120_000, 2));
        assertNull(cadence.onSteps(50, 30_000, 120_000, 2));
        assertEquals(-1, cadence.checkAt());
        assertNull(cadence.onSteps(30, 150_000, 150_000, 2));
        assertEquals(STARS, cadence.onSteps(30, 195_000, 195_000, 2).line());
        assertNull(cadence.finishIfIdle(3_600_000));
        assertEquals(-1, cadence.checkAt());
    }
}
