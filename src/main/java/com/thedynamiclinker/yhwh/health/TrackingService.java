package com.thedynamiclinker.yhwh.health;

import android.Manifest;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
import android.os.Build;
import android.os.IBinder;
import android.os.SystemClock;
import java.time.LocalTime;
import java.util.LinkedHashSet;
import java.util.Set;

public final class TrackingService extends Service implements SensorEventListener {
    static final String STATE_CHANGED = "com.thedynamiclinker.yhwh.health.TRACKING_STATE_CHANGED";

    enum State { STOPPED, STARTING, RUNNING }

    private static State state = State.STOPPED;
    // The service, sensor listener and alarm receiver all execute on the main looper.
    private static WalkingCadence cadence;
    private WalkStore store;
    private SensorManager sensors;

    static boolean supportsSteps(Context context) {
        return !stepSensors(context.getSystemService(SensorManager.class)).isEmpty();
    }

    static boolean motionAllowed(Context context) {
        return Build.VERSION.SDK_INT < 29
                || context.checkSelfPermission(Manifest.permission.ACTIVITY_RECOGNITION)
                        == PackageManager.PERMISSION_GRANTED;
    }

    static State state() { return state; }

    static void start(Context context) {
        if (state != State.STOPPED || !motionAllowed(context) || new WalkStore(context).paused()) return;
        setState(context, State.STARTING);
        try {
            context.startForegroundService(new Intent(context, TrackingService.class));
        } catch (IllegalStateException | SecurityException failure) {
            new WalkStore(context).markTrackingFailed();
            setState(context, State.STOPPED);
        }
    }

    private static void setState(Context context, State next) {
        if (state == next) return;
        state = next;
        context.sendBroadcast(new Intent(STATE_CHANGED).setPackage(context.getPackageName()));
    }

    static void checkWalkEnd(Context context) {
        if (state != State.RUNNING || cadence == null || !motionAllowed(context)) return;
        WalkStore store = new WalkStore(context);
        if (!store.enabled() || store.paused()) return;

        WalkingCadence.Notice notice = cadence.finishIfIdle(SystemClock.elapsedRealtime());
        if (notice != null) WalkNotifications.speak(context, store, notice);
        // While walking, recheck the latest deadline instead of resetting an alarm every step.
        if (cadence.checkAt() >= 0) WalkNotifications.checkAt(context, store, cadence.checkAt());
        else WalkNotifications.cancelCheck(context);
    }

    @Override public void onCreate() {
        super.onCreate();
        store = new WalkStore(this);
        cadence = new WalkingCadence();
        sensors = getSystemService(SensorManager.class);
        WalkNotifications.createChannels(this);
    }

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        if (state == State.RUNNING) return START_STICKY;

        boolean registered = false;
        try {
            startForeground(WalkNotifications.TRACKING_ID, WalkNotifications.tracking(this));
            if (store.enabled() && !store.paused() && motionAllowed(this)) {
                for (Sensor sensor : stepSensors(sensors)) {
                    if (sensors.registerListener(this, sensor, SensorManager.SENSOR_DELAY_NORMAL)) {
                        registered = true;
                        break;
                    }
                }
            }
        } catch (SecurityException | IllegalStateException failure) {
            // Access or the foreground start can be revoked while Android creates the service.
        }
        if (!registered) {
            if (store.enabled() && !store.paused() && motionAllowed(this)) store.markTrackingFailed();
            setState(this, State.STOPPED);
            stopSelf();
            return START_NOT_STICKY;
        }

        store.clearTrackingFailed();
        setState(this, State.RUNNING);
        return START_STICKY;
    }

    private static Set<Sensor> stepSensors(SensorManager sensors) {
        Set<Sensor> choices = new LinkedHashSet<>();
        if (sensors == null) return choices;
        choices.add(sensors.getDefaultSensor(Sensor.TYPE_STEP_COUNTER, true));
        choices.add(sensors.getDefaultSensor(Sensor.TYPE_STEP_DETECTOR, true));
        choices.add(sensors.getDefaultSensor(Sensor.TYPE_STEP_COUNTER, false));
        choices.add(sensors.getDefaultSensor(Sensor.TYPE_STEP_DETECTOR, false));
        choices.remove(null);
        return choices;
    }

    @Override public void onSensorChanged(SensorEvent event) {
        if (state != State.RUNNING) return;
        if (store.paused() || !motionAllowed(this)) {
            stopSelf();
            return;
        }

        int count = event.sensor.getType() == Sensor.TYPE_STEP_COUNTER
                ? cadence.counterDelta(Math.round(event.values[0])) : 1;
        if (count == 0) return;

        long now = SystemClock.elapsedRealtime();
        long stepTime = Math.min(now, event.timestamp / 1_000_000L);
        store.addSteps(count, System.currentTimeMillis() - (now - stepTime));
        StepWidget.changed(this);
        WalkingCadence.Notice notice = cadence.onSteps(count, stepTime, now, LocalTime.now().getHour());
        if (notice != null) {
            WalkNotifications.speak(this, store, notice);
            if (cadence.checkAt() >= 0) WalkNotifications.checkAt(this, store, cadence.checkAt());
        }
    }

    @Override public void onAccuracyChanged(Sensor sensor, int accuracy) {}

    @Override public IBinder onBind(Intent intent) { return null; }

    @Override public void onDestroy() {
        setState(this, State.STOPPED);
        if (sensors != null) sensors.unregisterListener(this);
        cadence = null;
        WalkNotifications.clear(this);
        stopForeground(STOP_FOREGROUND_REMOVE);
        super.onDestroy();
    }
}
