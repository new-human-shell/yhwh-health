package com.thedynamiclinker.yhwh.health;

import java.util.ArrayDeque;

/** Exercise alerts use sensor time (elapsed milliseconds), independent of the daily step totals. */
final class WalkingCadence {
    private static final int START_STEPS = 60;
    private static final long START_SPAN = 45_000L;
    private static final long START_WINDOW = 120_000L;
    private static final long START_GAP = 45_000L;
    private static final long STOP_GAP = 180_000L;
    private static final long MAX_EVENT_AGE = 30_000L;
    private static final long MAX_SUMMARY_AGE = 15 * 60_000L;

    enum Line { GET_UP, LEAVE_HOME, LAND, STARS, FINISHED }
    record Notice(Line line, long steps, long durationMillis) {}
    private record Batch(long time, int count) {}

    private final ArrayDeque<Batch> candidate = new ArrayDeque<>();
    private int previousCounter = -1;
    private long lastStep = -1;
    private long started = -1;
    private long steps;

    int counterDelta(int counter) {
        int change = previousCounter < 0 ? 0 : Math.max(0, counter - previousCounter);
        previousCounter = counter;
        return change;
    }

    Notice onSteps(int count, long stepTime, long now, int hour) {
        if (count <= 0 || stepTime < lastStep || stepTime > now) return null;

        // A delayed alarm must not join two walks or swallow the first steps of the next one.
        Notice finished = finishIfIdle(stepTime, now);
        if (started >= 0) {
            steps += count;
            lastStep = stepTime;
            return null;
        }

        if (stepTime - lastStep > START_GAP) {
            candidate.clear();
            steps = 0;
        }
        lastStep = stepTime;
        while (!candidate.isEmpty() && stepTime - candidate.getFirst().time > START_WINDOW) {
            steps -= candidate.removeFirst().count;
        }
        candidate.addLast(new Batch(stepTime, count));
        steps += count;
        long first = candidate.getFirst().time;
        if (steps < START_STEPS || stepTime - first < START_SPAN || now - stepTime > MAX_EVENT_AGE) {
            return finished;
        }

        started = first;
        candidate.clear();
        return new Notice(hour >= 20 || hour < 6 ? Line.STARS : Line.LAND, steps, stepTime - first);
    }

    long checkAt() {
        return started < 0 ? -1 : lastStep + STOP_GAP;
    }

    Notice finishIfIdle(long now) {
        return finishIfIdle(now, now);
    }

    private Notice finishIfIdle(long through, long now) {
        if (started < 0 || through < checkAt()) return null;
        Notice result = new Notice(Line.FINISHED, steps, lastStep - started);
        started = -1;
        steps = 0;
        return now - lastStep > MAX_SUMMARY_AGE ? null : result;
    }
}
