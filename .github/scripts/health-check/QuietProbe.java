package check.health;

import android.app.Activity;
import android.app.Instrumentation;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.content.Context;
import android.content.Intent;
import android.media.AudioManager;
import android.os.Bundle;
import android.os.SystemClock;
import android.provider.Settings;
import android.service.notification.StatusBarNotification;
import android.view.View;
import android.view.ViewGroup;
import android.widget.CheckBox;
import android.widget.TextView;
import android.view.inspector.WindowInspector;
import java.lang.reflect.Constructor;
import java.lang.reflect.Method;

public final class QuietProbe extends Instrumentation {
    private static final String NS = "com.thedynamiclinker.yhwh.health.";
    private String phase;
    private Context context;
    private NotificationManager manager;
    private Object store;
    private Class<?> storeClass, noticeClass, lineClass, channelClass;

    public void onCreate(Bundle args) {
        phase = args.getString("phase");
        super.onCreate(args);
        start();
    }

    public void onStart() {
        Bundle result = new Bundle();
        try {
            context = getTargetContext();
            manager = context.getSystemService(NotificationManager.class);
            if ("seed".equals(phase) || "seedBlocked".equals(phase)) {
                NotificationChannel old = new NotificationChannel("messages", "Messages",
                    phase.equals("seed") ? NotificationManager.IMPORTANCE_DEFAULT : NotificationManager.IMPORTANCE_NONE);
                old.enableVibration(true);
                old.setSound(Settings.System.DEFAULT_NOTIFICATION_URI, null);
                manager.createNotificationChannel(old);
                require(manager.getNotificationChannel("messages").getImportance() == old.getImportance(), "legacy fixture");
                context.getSharedPreferences("walking", 0).edit().putInt("step_goal", 11003).commit();
            } else {
                runChecks();
            }
            result.putString("proof", "PASS " + phase);
            finish(Activity.RESULT_OK, result);
        } catch (Throwable failure) {
            result.putString("proof", "FAIL " + phase + " " + android.util.Log.getStackTraceString(failure));
            finish(Activity.RESULT_CANCELED, result);
        }
    }

    private Class<?> type(String name) throws Exception {
        return Class.forName(NS + name, true, context.getClassLoader());
    }
    private Object make(Class<?> type, Class<?>[] args, Object... values) throws Exception {
        Constructor<?> ctor = type.getDeclaredConstructor(args);
        ctor.setAccessible(true);
        return ctor.newInstance(values);
    }
    private Object call(Class<?> type, Object target, String name, Class<?>[] args, Object... values) throws Exception {
        Method method = type.getDeclaredMethod(name, args);
        method.setAccessible(true);
        return method.invoke(target, values);
    }
    private static void require(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
    private void post(String kind) throws Exception {
        Object line = Enum.valueOf(lineClass.asSubclass(Enum.class),kind);
        Object notice = make(noticeClass, new Class[]{lineClass,long.class,long.class}, line,240L,90000L);
        call(channelClass,null,"speak",new Class[]{Context.class,storeClass,noticeClass},context,store,notice);
    }
    private void expectNotification(String channel) {
        long until = SystemClock.uptimeMillis() + (channel == null ? 500 : 3000);
        do {
            for (StatusBarNotification n:manager.getActiveNotifications()) {
                if(n.getId() != 2) continue;
                require(channel != null, "unexpected notification on " + n.getNotification().getChannelId());
                require(channel.equals(n.getNotification().getChannelId()), "wrong delivery channel");
                return;
            }
            SystemClock.sleep(70);
        } while (SystemClock.uptimeMillis()<until);
        require(channel == null, "no notification on " + channel);
    }
    private static View named(View v, String name) {
        if(v instanceof TextView && ((TextView)v).getText().toString().equals(name) && v.isShown()) return v;
        if(v instanceof ViewGroup) {
            ViewGroup g=(ViewGroup)v;
            for(int i=0;i<g.getChildCount();i++){View w=named(g.getChildAt(i),name); if(w!=null)return w;}
        }
        return null;
    }
    private View control(String name) {
        for(View root:WindowInspector.getGlobalWindowViews()){View v=named(root,name);if(v!=null)return v;}
        throw new AssertionError("Missing setting: " + name);
    }
    private void optInUsingSettings() {
        Intent launch=context.getPackageManager().getLaunchIntentForPackage(context.getPackageName());
        Activity a=startActivitySync(launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        waitForIdleSync();
        runOnMainSync(()->{
            int id=a.getResources().getIdentifier("open_walk_settings","id",context.getPackageName());
            require(a.findViewById(id).performClick(),"could not open Step settings");
        });
        waitForIdleSync();
        runOnMainSync(()->{
            CheckBox finished=(CheckBox)control("Notify me when a walk ends");
            CheckBox starts=(CheckBox)control("Also notify me when a walk starts");
            CheckBox quiet=(CheckBox)control("Quiet delivery (no sound or vibration)");
            require(finished.isChecked()&&!starts.isChecked()&&quiet.isChecked(),"defaults in Step settings");
            starts.performClick();quiet.performClick();control("Save").performClick();
        });
        waitForIdleSync();
        runOnMainSync(()->a.finish());
    }
    private void runChecks() throws Exception {
        channelClass=type("WalkNotifications");storeClass=type("WalkStore");
        lineClass=type("WalkingCadence$Line");noticeClass=type("WalkingCadence$Notice");
        store=make(storeClass,new Class[]{Context.class},context);
        AudioManager audio=context.getSystemService(AudioManager.class);
        int ringer=audio.getRingerMode();
        if(phase.equals("fresh")) require(ringer==AudioManager.RINGER_MODE_NORMAL,"fresh emulator ringer must be audible");
        call(channelClass,null,"createChannels",new Class[]{Context.class},context);
        NotificationChannel quiet=manager.getNotificationChannel("walk_summaries_quiet");
        require(quiet!=null && quiet.getImportance()==NotificationManager.IMPORTANCE_LOW
                    && quiet.getSound()==null && !quiet.shouldVibrate() && !quiet.canShowBadge(),"stored quiet channel");
        require(manager.getNotificationChannel("tracking").getImportance()==NotificationManager.IMPORTANCE_LOW,"tracking importance");
        if (phase.equals("blocked") || phase.equals("appBlocked")) {
            if(phase.equals("blocked"))require(manager.getNotificationChannel("messages").getImportance()==0,"legacy block was lost");
            if(phase.equals("appBlocked"))require(!manager.areNotificationsEnabled(),"app permit was restored");
            post("FINISHED"); expectNotification(null);
        } else {
            if(phase.equals("upgrade")) {
                require(context.getSharedPreferences("walking",0).getInt("step_goal",0)==11003,"prior settings were erased");
                require(manager.getNotificationChannel("messages").getImportance()==NotificationManager.IMPORTANCE_DEFAULT,"legacy channel importance changed");
            }
            for(String line:new String[]{"GET_UP","LEAVE_HOME","LAND","STARS"})post(line);
            expectNotification(null);
            post("FINISHED");expectNotification("walk_summaries_quiet");
            manager.cancel(2);SystemClock.sleep(350);
            optInUsingSettings();
            require((Boolean)call(storeClass,store,"alertStarts",new Class[0]),"start opt-in missing");
            require(!(Boolean)call(storeClass,store,"quietAlerts",new Class[0]),"Android routing opt-in missing");
            post("GET_UP");expectNotification("messages");
            manager.cancel(2);SystemClock.sleep(350);
            call(storeClass,store,"setAlertPreferences",new Class[]{boolean.class,boolean.class,boolean.class},false,true,true);
            post("FINISHED");expectNotification(null);
        }
        require(audio.getRingerMode()==ringer,"app changed system ringer");
    }
}
