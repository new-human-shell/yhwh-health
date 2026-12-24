package com.thedynamiclinker.yhwh.health;

import android.app.AlarmManager;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.text.format.DateUtils;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import java.text.NumberFormat;

final class WalkNotifications {
    private static final String MESSAGES_CHANNEL = "messages";
    private static final String QUIET_CHANNEL = "walk_summaries_quiet";
    static final int TRACKING_ID = 1;
    private static final String TRACKING_CHANNEL = "tracking";
    private static final int MESSAGE_ID = 2;

    static void createChannels(Context context) {
        NotificationManager manager = context.getSystemService(NotificationManager.class);
        manager.createNotificationChannel(quietChannel(TRACKING_CHANNEL, context.getString(R.string.tracking_channel)));
        manager.createNotificationChannel(quietChannel(QUIET_CHANNEL, context.getString(R.string.walk_quiet_channel)));
        manager.createNotificationChannel(new NotificationChannel(MESSAGES_CHANNEL,
                context.getString(R.string.messages_channel), NotificationManager.IMPORTANCE_DEFAULT));
    }

    private static NotificationChannel quietChannel(String id, String name) {
        NotificationChannel channel = new NotificationChannel(id, name, NotificationManager.IMPORTANCE_LOW);
        channel.setSound(null, null);
        channel.enableVibration(false);
        channel.setShowBadge(false);
        return channel;
    }

    static String messageChannel(Context context, WalkStore store) {
        // An existing blocked channel remains the user's opt-out on upgrade.
        NotificationManager manager = context.getSystemService(NotificationManager.class);
        NotificationChannel existing = manager.getNotificationChannel(MESSAGES_CHANNEL);
        if (existing != null && existing.getImportance() == NotificationManager.IMPORTANCE_NONE) return MESSAGES_CHANNEL;
        return store.quietAlerts() ? QUIET_CHANNEL : MESSAGES_CHANNEL;
    }

    static Notification tracking(Context context) {
        return notification(context, TRACKING_CHANNEL)
                .setContentTitle(context.getString(R.string.app_name))
                .setContentText(context.getString(R.string.tracking_notification))
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setShowWhen(false)
                .build();
    }

    static void speak(Context context, WalkStore store, WalkingCadence.Notice notice) {
        WalkingCadence.Line line = notice.line();
        String message = switch (line) {
            case GET_UP -> store.getUpMessage(context.getResources().getStringArray(R.array.get_up_messages));
            case LEAVE_HOME -> context.getString(R.string.leave_home);
            case LAND -> BuildConfig.LAND_PROMISE;
            case STARS -> context.getString(R.string.stars);
            case FINISHED -> context.getString(R.string.walk_summary,
                    NumberFormat.getIntegerInstance().format(notice.steps()),
                    DateUtils.formatElapsedTime(notice.durationMillis() / 1_000L));
        };
        store.remember(message, line);
        NotificationManager manager = context.getSystemService(NotificationManager.class);
        if (store.shouldNotify(line) && messagesEnabled(context, store)) {
            int title = line == WalkingCadence.Line.FINISHED ? R.string.walk_finished : R.string.walk_started;
            manager.notify(MESSAGE_ID, notification(context, messageChannel(context, store))
                    .setContentTitle(context.getString(title, context.getString(R.string.yhwh)))
                    .setContentText(message)
                    .setStyle(new Notification.BigTextStyle().bigText(message))
                    .setAutoCancel(true)
                    .build());
        }
    }

    static boolean messagesEnabled(Context context, WalkStore store) {
        NotificationManager manager = context.getSystemService(NotificationManager.class);
        NotificationChannel channel = manager.getNotificationChannel(messageChannel(context, store));
        return manager.areNotificationsEnabled()
                && (channel == null || channel.getImportance() != NotificationManager.IMPORTANCE_NONE);
    }

    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static Runnable pending;

    static void cancelCheck(Context context) {
        if (pending != null) MAIN.removeCallbacks(pending);
        pending = null;
        context.getSystemService(AlarmManager.class).cancel(action(context, TrackingReceiver.CHECK_END));
    }

    static void checkAt(Context context, WalkStore store, long elapsedMillis) {
        if (!store.alertsEnabled() || !messagesEnabled(context, store)) return;
        // The inexact alarm can be batched. The handler handles an awake phone
        // promptly and the alarm covers a sleeping CPU without an exact-alarm permission.
        if (pending != null) MAIN.removeCallbacks(pending);
        Context app = context.getApplicationContext();
        pending = () -> TrackingService.checkWalkEnd(app);
        MAIN.postDelayed(pending, Math.max(0L, elapsedMillis - SystemClock.elapsedRealtime()));
        context.getSystemService(AlarmManager.class).setAndAllowWhileIdle(
                AlarmManager.ELAPSED_REALTIME_WAKEUP, elapsedMillis,
                action(context, TrackingReceiver.CHECK_END));
    }

    static void clear(Context context) {
        cancelCheck(context);
        clearMessage(context);
    }

    static void clearMessage(Context context) {
        context.getSystemService(NotificationManager.class).cancel(MESSAGE_ID);
    }

    private static Notification.Builder notification(Context context, String channel) {
        Intent view = new Intent(context, MainActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        return new Notification.Builder(context, channel)
                .setSmallIcon(R.drawable.ic_notification)
                .setColor(context.getColor(R.color.accent))
                .setContentIntent(PendingIntent.getActivity(context, 0, view, PendingIntent.FLAG_IMMUTABLE));
    }

    private static PendingIntent action(Context context, String action) {
        return PendingIntent.getBroadcast(context, 0,
                new Intent(context, TrackingReceiver.class).setAction(action), PendingIntent.FLAG_IMMUTABLE);
    }
}
