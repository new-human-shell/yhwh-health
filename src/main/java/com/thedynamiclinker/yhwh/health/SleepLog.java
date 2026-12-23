package com.thedynamiclinker.yhwh.health;

import android.content.SharedPreferences;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

final class SleepLog {
    private static final String ENABLED_AT = "enabled_at";
    private static final String IGNORE_BEFORE = "ignore_before";
    private static final String SESSION = "session.";

    record Session(long startMillis, long endMillis, boolean incomplete) {
        boolean valid() { return startMillis > 0 && endMillis > startMillis; }
    }

    private final SharedPreferences preferences;

    SleepLog(SharedPreferences preferences) { this.preferences = preferences; }

    boolean enabled() { return preferences.getLong(ENABLED_AT, 0) > 0; }

    void enable(long now) { preferences.edit().putLong(ENABLED_AT, now).apply(); }

    void disable() { preferences.edit().remove(ENABLED_AT).apply(); }

    List<Session> latest() {
        return new ArrayList<>(readSessions().descendingMap().values());
    }

    // A user-selected backup may predate opt-in. Restore does not change subscriptions.
    int restore(List<Session> incoming) {
        synchronized (preferences) {
            SharedPreferences.Editor edit = preferences.edit();
            int added = 0;
            java.util.Set<Long> seen = new java.util.HashSet<>();
            for (Session session : incoming) {
                String key = SESSION + session.endMillis();
                if (!session.valid() || preferences.contains(key) || !seen.add(session.endMillis())) continue;
                edit.putString(key, session.startMillis() + ":" + session.incomplete());
                added++;
            }
            if (added != 0) edit.apply();
            return added;
        }
    }

    boolean record(List<Session> incoming) {
        synchronized (preferences) { return recordLive(incoming); }
    }

    private boolean recordLive(List<Session> incoming) {
        long enabledAt = preferences.getLong(ENABLED_AT, 0);
        if (enabledAt <= 0) return false;
        long cutoff = Math.max(enabledAt, preferences.getLong(IGNORE_BEFORE, 0));
        TreeMap<Long, Session> sessions = readSessions();
        SharedPreferences.Editor edit = preferences.edit();
        boolean changed = false;
        for (Session session : incoming) {
            if (!session.valid() || session.endMillis() < cutoff) continue;
            Session previous = sessions.get(session.endMillis());
            if (session.equals(previous) || previous != null && !previous.incomplete() && session.incomplete()) continue;
            sessions.put(session.endMillis(), session);
            edit.putString(SESSION + session.endMillis(), session.startMillis() + ":" + session.incomplete());
            changed = true;
        }
        if (changed) edit.apply();
        return changed;
    }

    void clear(long now) {
        SharedPreferences.Editor edit = preferences.edit().putLong(IGNORE_BEFORE, now);
        for (String key : preferences.getAll().keySet()) {
            if (key.startsWith(SESSION)) edit.remove(key);
        }
        edit.apply();
    }

    private TreeMap<Long, Session> readSessions() {
        TreeMap<Long, Session> sessions = new TreeMap<>();
        for (Map.Entry<String, ?> entry : preferences.getAll().entrySet()) {
            if (!entry.getKey().startsWith(SESSION) || !(entry.getValue() instanceof String value)) continue;
            int split = value.indexOf(':');
            if (split < 1) continue;
            try {
                long endMillis = Long.parseLong(entry.getKey().substring(SESSION.length()));
                long startMillis = Long.parseLong(value.substring(0, split));
                Session session = new Session(startMillis, endMillis, Boolean.parseBoolean(value.substring(split + 1)));
                if (session.valid()) sessions.put(endMillis, session);
            } catch (NumberFormatException ignored) {
                // Skip damaged records, keeping the rest of the history readable.
            }
        }
        return sessions;
    }
}
