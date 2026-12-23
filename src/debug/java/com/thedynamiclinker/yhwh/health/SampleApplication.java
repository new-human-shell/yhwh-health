package com.thedynamiclinker.yhwh.health;

import android.app.Application;
import java.time.*;
import java.util.Collections;

// Only the disposable emulator branch uses illustrative records.
public final class SampleApplication extends Application {
  @Override public void onCreate(){
    super.onCreate();
    WalkStore store = new WalkStore(this);
    if (!store.stepHistory().isEmpty()) return;
    try {
      var testStore = new WalkStore(getSharedPreferences("synthetic_walk",MODE_PRIVATE));
      var testLog = new SleepLog(getSharedPreferences("synthetic_sleep",MODE_PRIVATE));
      var date = LocalDate.of(2021,4,1);
      long t = date.atStartOfDay(ZoneId.of("UTC")).toEpochSecond()/60;
      StringBuilder entries=new StringBuilder();
      for (int k=0;k<1080;k++){
        if (k>0)entries.append(",");
        entries.append("["+(t+k)+",3,3]");
      }
      String json="{\"format\":\"yhwh-health/1\",\"zone\":\"UTC\",\"note\":\"example\",\"steps\":[{\"date\":\"2021-04-01\",\"total\":3240,\"minutes\":["+entries+"]}],\"sleep\":[{\"start\":\"2021-04-01T18:00:00+00:00\",\"end\":\"2021-04-01T22:15:00+00:00\",\"incomplete\":true,\"durationMinutes\":255}]}";
      var a = HealthBackup.read(new java.io.ByteArrayInputStream(json.getBytes()));
      a.merge(testStore,testLog);
      var buf = new java.io.ByteArrayOutputStream();
      HealthBackup.write(testStore,testLog,buf);
      var b = HealthBackup.read(new java.io.ByteArrayInputStream(buf.toByteArray()));
      var dest = new WalkStore(getSharedPreferences("synthetic_restore",MODE_PRIVATE));
      var destLog = new SleepLog(getSharedPreferences("synthetic_restored_sleep",MODE_PRIVATE));
      b.merge(dest,destLog);
      b.merge(dest,destLog);
      if(dest.minutes(date).size()!=1080 || dest.minutes(date).get(0).estimated()!=3 || !destLog.latest().get(0).incomplete() || destLog.enabled() || dest.stepHistory().get(0).steps()!=3240 || destLog.latest().size()!=1)throw new AssertionError("Round trip failed");
      android.util.Log.i("BackupCheck","SYNTHETIC ROUND TRIP PASSED");
    } catch(Exception ex){ throw new IllegalStateException(ex); }
    SleepLog log = new SleepLog(getSharedPreferences("sleep_sessions", MODE_PRIVATE));
    log.enable(1);
    for (int i = 32; i>=0; i--) {
      long midnight = LocalDate.now().minusDays(i).atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli();
      for(int j=0;j<4;j++) {
        int minute = 420+j*174+i*3;
        for(int k=0;k<12+i%10;k++) store.addSteps(60+(j*7+i*17+k*7)%42, midnight+(minute+k)*60000L);
      }
      log.record(Collections.singletonList(new SleepLog.Session(midnight-3600000L, midnight+(390-i*2)*60000L, false)));
    }
    log.disable();
    long epoch=LocalDate.now().minusDays(1).atStartOfDay(ZoneId.systemDefault()).toEpochSecond()/60;
    java.util.List<WalkStore.Minute> mins=new java.util.ArrayList<>();
    for(int i=450;i<1200;i++)mins.add(new WalkStore.Minute(epoch+i,3,3));
    store.importDay(LocalDate.now().minusDays(1),2250,mins);
  }
}
