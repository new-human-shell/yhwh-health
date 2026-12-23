package com.thedynamiclinker.yhwh.health;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.widget.RemoteViews;
import java.text.NumberFormat;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Locale;

/** All widgets show today's local count. No separate sensor subscription. */
public final class StepWidget extends AppWidgetProvider {
    private static final String MIDNIGHT = StepWidget.class.getName() + ".MIDNIGHT";
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static boolean absent;
    private static long nextUpdate;
    private static Runnable pending;

    // Sensor callbacks and this receiver both run on the main looper. Keep the final
    // update of a walk even when there are no more steps after the throttle window.
    static void changed(Context context) {
        if (absent || pending != null) return;
        if (SystemClock.uptimeMillis() >= nextUpdate) {
            refresh(context);
        } else {
            Context app = context.getApplicationContext();
            pending = () -> refresh(app);
            MAIN.postAtTime(pending, nextUpdate);
        }
    }

    static void refresh(Context context) {
        cancelPending();
        AppWidgetManager manager = AppWidgetManager.getInstance(context);
        int[] ids = manager == null ? new int[0]
                : manager.getAppWidgetIds(new ComponentName(context, StepWidget.class));
        absent = ids.length == 0;
        if (absent) return;
        nextUpdate = SystemClock.uptimeMillis() + 30_000;
        WalkStore store = new WalkStore(context);
        int steps = store.stepsToday(), goal = store.goal();
        Locale locale = context.getResources().getConfiguration().getLocales().get(0);
        NumberFormat integer = NumberFormat.getIntegerInstance(locale);
        NumberFormat decimal = NumberFormat.getNumberInstance(locale);
        decimal.setMinimumFractionDigits(2);
        decimal.setMaximumFractionDigits(2);
        String distance = decimal.format(store.estimate(steps));
        String unit = context.getString(store.miles() ? R.string.miles : R.string.kilometers);
        RemoteViews views = new RemoteViews(context.getPackageName(), R.layout.widget_steps);
        views.setTextViewText(R.id.widget_title,
                context.getString(store.paused() ? R.string.widget_paused : R.string.widget_today));
        views.setTextViewText(R.id.widget_count, integer.format(steps));
        views.setTextViewText(R.id.widget_detail, context.getString(R.string.widget_summary,
                distance, unit, integer.format(goal)));
        views.setProgressBar(R.id.widget_goal, goal, Math.min(steps, goal), false);
        Intent open = new Intent(context, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP);
        views.setOnClickPendingIntent(R.id.widget_root,
                PendingIntent.getActivity(context, 1, open, PendingIntent.FLAG_IMMUTABLE));
        manager.updateAppWidget(ids, views);
    }

    private static void cancelPending() {
        if (pending != null) MAIN.removeCallbacks(pending);
        pending = null;
    }

    private static PendingIntent rollover(Context context) {
        Intent intent = new Intent(context, StepWidget.class).setAction(MIDNIGHT);
        return PendingIntent.getBroadcast(context, 0, intent, PendingIntent.FLAG_IMMUTABLE);
    }

    @Override public void onUpdate(Context context, AppWidgetManager manager, int[] ids) {
        refreshAndSchedule(context);
    }

    private static void refreshAndSchedule(Context context) {
        refresh(context);
        if (absent) return;
        // Non-wakeup, inexact refresh. The next local day can be 23 or 25 hours away.
        ZoneId zone = ZoneId.systemDefault();
        long tomorrow = LocalDate.now(zone).plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli();
        context.getSystemService(AlarmManager.class).set(AlarmManager.RTC, tomorrow, rollover(context));
    }

    @Override public void onReceive(Context context, Intent intent) {
        String action = intent.getAction();
        if (MIDNIGHT.equals(action) || Intent.ACTION_TIME_CHANGED.equals(action)
                || Intent.ACTION_TIMEZONE_CHANGED.equals(action) || Intent.ACTION_BOOT_COMPLETED.equals(action)) {
            refreshAndSchedule(context);
        } else {
            super.onReceive(context, intent);
        }
    }

    @Override public void onDisabled(Context context) {
        absent = true;
        cancelPending();
        context.getSystemService(AlarmManager.class).cancel(rollover(context));
    }
}
