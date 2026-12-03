package com.cameron.morningdrive;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Context;
import android.content.Intent;
import android.os.SystemClock;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewParent;
import android.view.inspector.WindowInspector;
import android.widget.ListView;
import android.widget.TextView;
import android.widget.TimePicker;

import java.util.Arrays;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.FutureTask;
import java.util.function.Predicate;

/** Drives the actual day editor, location picker and time picker in the target process. */
final class PlannerUiSmoke {
    private final Instrumentation instrumentation;
    private final Context app;

    PlannerUiSmoke(Instrumentation instrumentation) {
        this.instrumentation=instrumentation;
        this.app=instrumentation.getTargetContext();
    }

    private <T> T onUi(Callable<T> action) throws Exception {
        long deadline=SystemClock.elapsedRealtime()+25000;
        while(true) {
            instrumentation.waitForIdleSync();
            FutureTask<T> task=new FutureTask<>(action);
            instrumentation.runOnMainSync(task);
            try { return task.get(); }
            catch(ExecutionException error) {
                // Showing or dismissing a dialog transfers focus asynchronously.
                if(!(error.getCause() instanceof MissingControl)||SystemClock.elapsedRealtime()>=deadline) throw error;
                SystemClock.sleep(75);
            }
        }
    }

    private static View match(View view,Predicate<View> predicate) {
        if(!view.isShown()) return null;
        if(predicate.test(view)) return view;
        if(view instanceof ViewGroup) {
            ViewGroup group=(ViewGroup)view;
            for(int i=0;i<group.getChildCount();i++) {
                View found=match(group.getChildAt(i),predicate);
                if(found!=null) return found;
            }
        }
        return null;
    }

    private static class MissingControl extends AssertionError {
        MissingControl(String label) { super("Missing control: "+label); }
    }
    private View control(String label,Predicate<View> predicate) {
        // Inspect the newest visible decor. System window focus may lag the resumed
        // activity or dialog on a software-rendered emulator.
        List<View> windows=WindowInspector.getGlobalWindowViews();
        for(int i=windows.size()-1;i>=0;i--) {
            View window=windows.get(i);
            if(!window.isShown() || window.getWindowVisibility()!=View.VISIBLE) continue;
            View found=match(window,predicate);
            if(found!=null) return found;
            throw new MissingControl(label+" in "+window.getClass().getSimpleName()+" ("+((android.view.WindowManager.LayoutParams)window.getLayoutParams()).getTitle()+")");
        }
        throw new MissingControl(label+" ("+windows.size()+" decor views, none visible)");
    }

    private static boolean labeled(View view,String label) {
        return label.contentEquals(view.getContentDescription()==null?"":view.getContentDescription())
                || (view instanceof TextView && label.contentEquals(((TextView)view).getText()));
    }

    private void tap(String label) throws Exception {
        boolean clicked=onUi(() -> {
            View current=control(label,v -> labeled(v,label));
            while(!current.isClickable()) {
                ViewParent parent=current.getParent();
                if(parent instanceof ListView) {
                    ListView list=(ListView)parent;
                    int position=list.getPositionForView(current);
                    if(position!=ListView.INVALID_POSITION)
                        return list.performItemClick(current,position,list.getItemIdAtPosition(position));
                }
                if(!(parent instanceof View)) throw new AssertionError("Cannot tap "+label);
                current=(View)parent;
            }
            return current.performClick();
        });
        if(!clicked) throw new AssertionError("Control ignored tap on "+label);
    }

    private void setAfternoon() throws Exception {
        onUi(() -> {
            TimePicker picker=(TimePicker)control("time picker",v -> v instanceof TimePicker);
            picker.setHour(15);
            picker.setMinute(0);
            return control("confirm time",v -> v.getId()==android.R.id.button1).performClick();
        });
    }

    private Activity openPlanner() {
        return instrumentation.startActivitySync(new Intent(app,MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
    }

    void run() throws Exception {
        Config seed=new Config();
        for(String name:Arrays.asList("Office","Job","Gas","Grocery","Home"))
            seed.locations.add(new Config.Location(name,name,name+" address"));
        Config.save(app,seed,false);
        Activity planner=openPlanner();
        tap("Friday");
        tap("+ Add trip");
        tap("Office");
        tap("+ Add stop");
        tap("Job");
        tap("+ Add trip");
        setAfternoon();
        tap("Gas");
        tap("+ Add stop");
        tap("Home");
        tap("+ Add stop");
        tap("Grocery");
        tap("3. Grocery · Destination\nGrocery address");
        tap("Move earlier");
        tap("Done");
        if(!Config.load(app).days[4].trips.isEmpty()) throw new AssertionError("Day edits saved before Save schedule");
        tap("Save schedule");
        onUi(() -> { planner.finish(); return null; });

        Activity reopened=openPlanner();
        try {
            onUi(() -> control("Office → Job",v -> labeled(v,"Office → Job")));
            onUi(() -> control("Gas → Grocery → Home",v -> labeled(v,"Gas → Grocery → Home")));
            Config plan=Config.load(app);
            Config.Day friday=plan.days[4];
            if(!friday.enabled||friday.trips.size()!=2) throw new AssertionError("Saved Friday needs two departures");
            Config.Trip morning=friday.trips.get(0),afternoon=friday.trips.get(1);
            if(morning.customTime||plan.defaultHour!=7||plan.defaultMinute!=0||!morning.stops.equals(Arrays.asList("Office","Job")))
                throw new AssertionError("7 AM Friday route did not persist");
            if(!afternoon.customTime||afternoon.hour!=15||afternoon.minute!=0||!afternoon.stops.equals(Arrays.asList("Gas","Grocery","Home")))
                throw new AssertionError("3 PM Friday route did not persist");
        } finally {
            onUi(() -> { reopened.finish(); return null; });
        }
    }
}
