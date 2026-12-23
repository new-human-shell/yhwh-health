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
  }
}
