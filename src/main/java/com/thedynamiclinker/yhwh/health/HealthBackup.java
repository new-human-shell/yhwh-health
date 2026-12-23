package com.thedynamiclinker.yhwh.health;

import android.content.Context;
import android.util.JsonReader;
import android.util.JsonToken;
import android.util.JsonWriter;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.io.OutputStreamWriter;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.TreeMap;

/** Only local steps and sleep. Never export Health Connect data or opt-in state. */
final class HealthBackup {
    private static final String FORMAT = "yhwh-health/1";
    private record Day(int total, List<WalkStore.Minute> samples) {}
    private final TreeMap<LocalDate, Day> days = new TreeMap<>();
    private final List<SleepLog.Session> nights = new ArrayList<>();
    private long steps, estimated;
    private int samples;

    private static SleepLog sleepLog(Context context) {
        return new SleepLog(context.getSharedPreferences("sleep_sessions", Context.MODE_PRIVATE));
    }

    static void write(Context context, OutputStream out) throws IOException {
        write(new WalkStore(context), sleepLog(context), out);
    }

    static void write(WalkStore store, SleepLog log, OutputStream out) throws IOException {
        ZoneId zone = ZoneId.systemDefault();
        JsonWriter json = new JsonWriter(new OutputStreamWriter(out, StandardCharsets.UTF_8));
        json.beginObject().name("format").value(FORMAT).name("zone").value(zone.getId());
        json.name("steps").beginArray();
        for (WalkStore.Day day : store.stepHistory()) {
            json.beginObject().name("date").value(day.date().toString());
            json.name("minutes").beginArray();
            long timed = 0;
            for (WalkStore.Minute m : store.minutes(day.date())) {
                json.beginArray().value(m.epochMinute()).value(m.steps()).value(m.estimated()).endArray();
                timed += m.steps();
            }
            // A live step may have arrived since the daily index snapshot.
            json.endArray().name("total").value(Math.max(timed, day.steps())).endObject();
        }
        json.endArray().name("sleep").beginArray();
        for (SleepLog.Session s : log.latest()) {
            json.beginObject()
                .name("start").value(Instant.ofEpochMilli(s.startMillis()).atZone(zone).toOffsetDateTime().toString())
                .name("end").value(Instant.ofEpochMilli(s.endMillis()).atZone(zone).toOffsetDateTime().toString())
                .name("incomplete").value(s.incomplete()).endObject();
        }
        json.endArray().endObject();
        json.flush();
    }

    static HealthBackup read(InputStream in) throws IOException {
        HealthBackup backup = new HealthBackup();
        JsonReader json = new JsonReader(new InputStreamReader(in, StandardCharsets.UTF_8));
        try {
            json.beginObject();
            boolean format = false, steps = false, sleep = false;
            Set<String> names = new HashSet<>();
            while (json.hasNext()) {
                String name = json.nextName();
                require(names.add(name));
                switch (name) {
                    case "format" -> format = FORMAT.equals(json.nextString());
                    case "steps" -> {
                        steps = true;
                        json.beginArray();
                        while (json.hasNext()) backup.readDay(json);
                        json.endArray();
                    }
                    case "sleep" -> {
                        sleep = true;
                        Set<Long> ends = new HashSet<>();
                        json.beginArray();
                        while (json.hasNext()) {
                            SleepLog.Session session = readSession(json);
                            require(ends.add(session.endMillis()) && ends.size() <= 100_000);
                            backup.nights.add(session);
                        }
                        json.endArray();
                    }
                    default -> json.skipValue();
                }
            }
            json.endObject();
            require(format && steps && sleep && json.peek() == JsonToken.END_DOCUMENT);
            return backup;
        } catch (RuntimeException malformed) {
            throw new IOException("Invalid YHWH Health backup.", malformed);
        }
    }

    private void readDay(JsonReader json) throws IOException {
        LocalDate date = null;
        int total = -1;
        long timed = 0;
        List<WalkStore.Minute> entries = new ArrayList<>();
        Set<Long> seen = new HashSet<>();
        Set<String> names = new HashSet<>();
        json.beginObject();
        while (json.hasNext()) {
            String key = json.nextName();
            require(names.add(key));
            switch (key) {
                case "date" -> date = LocalDate.parse(json.nextString());
                case "total" -> total = json.nextInt();
                case "minutes" -> {
                    json.beginArray();
                    while (json.hasNext()) {
                        json.beginArray();
                        long minute = json.nextLong();
                        int count = json.nextInt(), estimate = json.nextInt();
                        json.endArray();
                        require(count > 0 && estimate >= 0 && estimate <= count && seen.add(minute));
                        require(++samples <= 4_000_000 && entries.size() < 3000);
                        entries.add(new WalkStore.Minute(minute, count, estimate));
                        timed += count;
                        estimated += estimate;
                    }
                    json.endArray();
                }
                default -> json.skipValue();
            }
        }
        json.endObject();
        require(date != null && date.getYear() >= 1970 && date.getYear() <= 2200 && total >= timed);
        require(!days.containsKey(date));
        for (WalkStore.Minute entry : entries) {
            // Allow UTC offsets on both sides of the date line.
            long relative = entry.epochMinute() - date.toEpochDay() * 1440L;
            require(relative >= -1080 && relative < 2520);
        }
        steps += total;
        days.put(date, new Day(total, entries));
    }

    private static SleepLog.Session readSession(JsonReader json) throws IOException {
        long from = -1, until = -1;
        boolean incomplete = false;
        Set<String> names = new HashSet<>();
        json.beginObject();
        while (json.hasNext()) {
            String key = json.nextName();
            require(names.add(key));
            switch (key) {
                case "start" -> from = OffsetDateTime.parse(json.nextString()).toInstant().toEpochMilli();
                case "end" -> until = OffsetDateTime.parse(json.nextString()).toInstant().toEpochMilli();
                case "incomplete" -> incomplete = json.nextBoolean();
                default -> json.skipValue();
            }
        }
        json.endObject();
        SleepLog.Session s = new SleepLog.Session(from, until, incomplete);
        require(s.valid() && until - from <= 7 * 86_400_000L && until < 7_300_000_000_000L);
        return s;
    }

    private static void require(boolean valid) throws IOException {
        if (!valid) throw new IOException("Invalid or unsupported YHWH Health backup.");
    }

    String summary() {
        String dates = days.isEmpty() ? "" : days.firstKey() + " – " + days.lastKey() + "\n";
        return dates + String.format(Locale.getDefault(), "%,d steps across %,d days\n%,d sleep intervals",
            steps, days.size(), nights.size())
            + (estimated > 0 ? "\n" + HistoryActivity.number(estimated) + " steps have estimated times." : "")
            + "\n\nMerge with local history? Each minute keeps the larger count. Saved daily totals "
            + "never decrease. Existing sleep intervals with the same end time are kept. "
            + "Importing again won’t duplicate records.";
    }

    String apply(Context context) throws IOException {
        return merge(new WalkStore(context), sleepLog(context));
    }

    String merge(WalkStore store, SleepLog sleep) {
        long added = 0;
        for (var row : days.entrySet()) {
            added += store.importDay(row.getKey(), row.getValue().total(), row.getValue().samples());
        }
        int restored = sleep.restore(nights);
        return String.format(Locale.getDefault(), "Added %,d steps and %,d sleep intervals.", added, restored);
    }
}
