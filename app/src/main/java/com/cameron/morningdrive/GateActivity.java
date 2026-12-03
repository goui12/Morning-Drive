package com.cameron.morningdrive;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import java.time.*;

/** Mark handled only after Android actually resumes this activity, never on a background launch attempt. */
public final class GateActivity extends Activity {
    private boolean dispatched;

    static Intent launchIntent(Context context) {
        // An older version could leave Maps on a task originally opened for the gate.
        // A fresh gate must resume and deliver this departure even if that task still exists.
        return new Intent(context, GateActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK
                | Intent.FLAG_ACTIVITY_MULTIPLE_TASK | Intent.FLAG_ACTIVITY_NO_ANIMATION);
    }

    @Override public void onCreate(Bundle state) { super.onCreate(state); }
    @Override public void onResume() {
        super.onResume();
        if(dispatched) return;
        getWindow().getDecorView().post(() -> dispatch());
    }
    private void dispatch() {
        if(dispatched||isFinishing()) return;
        dispatched=true;
        Engine.Departure departure=Engine.dueDeparture(this);
        if(departure==null||departure.epochDay!=LocalDate.now().toEpochDay()||!MonitorService.unlocked(this)) { finish(); return; }
        try {
            // Deliver ACTION_VIEW again even when the previous drive used the same address.
            Intent route = Navigator.intent(departure.addresses())
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
            startActivity(route);
            Config.handled(this,departure.epochDay,departure.tripId,departure.time);
        } catch (android.content.ActivityNotFoundException e) {
            Config.status(this,"Install or enable Google Maps. Departure still pending.");
        } catch (SecurityException e) {
            Config.status(this,"Maps launch was blocked. Departure still pending.");
        }
        Engine.refresh(this);
        MonitorService.update(this);
        finish();
    }
}
