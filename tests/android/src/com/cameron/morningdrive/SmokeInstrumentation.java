package com.cameron.morningdrive;

import android.app.*;
import android.content.*;
import android.os.*;
import android.net.Uri;
import java.io.*;
import java.time.*;
import java.time.temporal.TemporalAdjusters;
import java.util.Arrays;
import java.util.Collections;

/** Emulator-only runtime tests. The companion Maps probe never performs real navigation. */
public final class SmokeInstrumentation extends Instrumentation {
    private Context app;
    private int checks;
    private String mode;
    @Override public void onCreate(Bundle args) {
        super.onCreate(args);
        mode=args==null?"":args.getString("mode","");
        start();
    }
    private void check(boolean ok,String name) {
        if(!ok) throw new AssertionError(name);
        checks++;
        Bundle b=new Bundle(); b.putString("stream","PASS "+name+"\n"); sendStatus(0,b);
    }
    private void pause(long ms) { SystemClock.sleep(ms); }
    private String shell(String command) throws Exception {
        ParcelFileDescriptor fd=getUiAutomation().executeShellCommand(command);
        ByteArrayOutputStream out=new ByteArrayOutputStream();
        try(InputStream in=new ParcelFileDescriptor.AutoCloseInputStream(fd)) {
            byte[] buf=new byte[4096]; int n; while((n=in.read(buf))!=-1) out.write(buf,0,n);
        }
        return out.toString("UTF-8");
    }
    private void main(Runnable r) { runOnMainSync(r); waitForIdleSync(); }
    private void reset() {
        main(() -> MonitorService.stop(app));
        app.getSharedPreferences("schedule",0).edit().clear().commit();
        Engine.refresh(app);
    }
    private Config.Trip trip(String... stops) {
        Config.Trip trip=new Config.Trip();
        trip.stops.addAll(Arrays.asList(stops));
        return trip;
    }
    private Config demoPlan() {
        Config c=new Config();
        c.locations.add(new Config.Location("airport","Airport","7000 NE Airport Way, Portland OR"));
        c.locations.add(new Config.Location("bank","Bank","123 Main Street, Portland OR"));
        c.locations.add(new Config.Location("arena","Arena","1 Center Court, Portland OR"));
        c.defaultHour=7; c.defaultMinute=0;
        for(int i=0;i<5;i++) {
            c.days[i].enabled=true;
            c.days[i].trips.add(i==4?trip("bank","arena"):trip(i%2==0?"airport":"bank"));
        }
        Config.Trip tuesday=c.days[1].trips.get(0);
        tuesday.customTime=true; tuesday.hour=8; tuesday.minute=30;
        Config.Trip errands=trip("arena","bank","airport");
        errands.customTime=true; errands.hour=15; errands.minute=0;
        c.days[4].trips.add(errands);
        return c;
    }
    private void testMigration() {
        long eligible=System.currentTimeMillis()-100000;
        long handled=LocalDate.now().with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)).toEpochDay();
        app.getSharedPreferences("schedule",0).edit().clear()
            .putString("address","Legacy work address")
            .putInt("hour",6).putInt("minute",45).putInt("days",21)
            .putBoolean("enabled",true).putLong("eligible",eligible)
            .putLong("handled",handled).commit();
        Config old=Config.load(app);
        check(old.locations.size()==1&&"Legacy work address".equals(old.locations.get(0).address),"version 1 address migrates to saved location");
        check("Saved location".equals(old.locations.get(0).name),"legacy location has a readable name");
        check(old.defaultHour==6&&old.defaultMinute==45,"legacy departure time preserved");
        for(int i=0;i<7;i++) check(old.days[i].enabled==((21&(1<<i))!=0),"legacy weekday "+i+" preserved");
        check(old.enabled&&old.eligibleAfter==eligible,"migration preserves automation and eligibility");
        Config.Trip monday=old.days[0].trips.get(0);
        check(monday.stops.equals(Collections.singletonList(old.locations.get(0).id)),"legacy Monday becomes a one-stop trip");
        check(old.handledDay==handled&&old.handledTrips.contains(monday.id),"migration preserves the handled Monday trip");
        Config again=Config.load(app);
        check(again.locations.size()==1,"repeated loading does not duplicate migrated place");
    }
    private void testWeeklyPersistence() {
        Config advance=demoPlan();
        for(Config.Day day:advance.days) day.enabled=false;
        Config.save(app,advance);
        check(!Config.load(app).enabled&&Config.load(app).locations.size()==3,"locations can be saved before any days are assigned");
        Config.save(app,demoPlan());
        Config c=Config.load(app);
        check(c.enabled&&c.valid()&&c.locations.size()==3,"save persists three named locations and activates weekly plan");
        check(c.eligibleAfter>System.currentTimeMillis()-10000,"saving excludes already missed departures");
        check("airport".equals(c.days[0].trips.get(0).stops.get(0))&&"airport".equals(c.days[2].trips.get(0).stops.get(0)),"Monday and Wednesday share Airport");
        check("bank".equals(c.days[1].trips.get(0).stops.get(0))&&"bank".equals(c.days[3].trips.get(0).stops.get(0)),"Tuesday and Thursday share Bank");
        Config.Trip tuesday=c.days[1].trips.get(0);
        check(c.defaultHour==7&&!c.days[0].trips.get(0).customTime&&tuesday.customTime&&tuesday.hour==8&&tuesday.minute==30,"default time and trip override persist");
        check(c.days[4].trips.size()==2&&!c.days[5].enabled&&!c.days[6].enabled,"Friday retains two trips and the weekend stays off");
        Config.Trip morning=c.days[4].trips.get(0), afternoon=c.days[4].trips.get(1);
        check(!morning.customTime&&morning.stops.equals(Arrays.asList("bank","arena")),"Friday morning retains two ordered stops");
        check(afternoon.customTime&&afternoon.hour==15&&afternoon.minute==0&&afternoon.stops.equals(Arrays.asList("arena","bank","airport")),"Friday afternoon retains three ordered stops and a separate time");
        c.findLocation("bank").name="Downtown Bank";
        c.locations.add(new Config.Location("extra","Temporary","42 Test Lane"));
        Config.save(app,c);
        c=Config.load(app);
        check("Downtown Bank".equals(c.findLocation("bank").name)&&"bank".equals(c.days[1].trips.get(0).stops.get(0)),"renaming place retains day assignment");
        check(c.locations.size()==4,"preemptive unassigned place is saved");
        c.locations.remove(c.findLocation("extra")); Config.save(app,c);
        check(Config.load(app).findLocation("extra")==null,"removing unassigned place persists");
        long next=Engine.nextTime(app);
        check(next>System.currentTimeMillis(),"weekly next departure is in the future");
        Engine.skipNext(app);
        long skipDate=Instant.ofEpochMilli(next).atZone(ZoneId.systemDefault()).toLocalDate().toEpochDay();
        Config skipped=Config.load(app);
        check(skipped.skipDay==skipDate&&!skipped.skipTrip.isEmpty()&&Engine.hasSkip(app),"skip-next persists the trip identity and date");
        check(Engine.nextTime(app)>next,"skip advances to another scheduled departure");
        Engine.clearSkip(app);
        check(!Engine.hasSkip(app)&&Engine.nextTime(app)==next,"undo skip restores original departure");
        Config.setEnabled(app,false); Engine.refresh(app);
        check(!Config.load(app).enabled&&Engine.nextTime(app)==0,"disable cancels future automation");
        check(Config.load(app).locations.size()==3,"disable retains saved locations");
        Config.setEnabled(app,true);
        check(Config.load(app).enabled,"enable restores weekly automation");
    }
    private static final String GAS_ADDRESS="Gas & Go #2, Portland OR";
    private static final String STORE_ADDRESS="Café + Market, Portland OR";
    private static final String HOME_ADDRESS="Home, Portland OR";

    private void testMapsIntents() {
        Intent one=Navigator.intent(Collections.singletonList("Office & Annex, Portland OR"));
        check(Intent.ACTION_VIEW.equals(one.getAction())&&"com.google.android.apps.maps".equals(one.getPackage()),"single-stop intent targets Maps");
        check("google.navigation:q=Office%20%26%20Annex%2C%20Portland%20OR&mode=d".equals(one.getDataString()),"single-stop trip retains direct driving navigation");

        Intent many=Navigator.intent(Arrays.asList(GAS_ADDRESS,STORE_ADDRESS,HOME_ADDRESS));
        check(Intent.ACTION_VIEW.equals(many.getAction())&&"com.google.android.apps.maps".equals(many.getPackage()),"multi-stop intent targets Maps");
        Uri route=many.getData();
        check("https".equals(route.getScheme())&&"www.google.com".equals(route.getHost())&&"/maps/dir/".equals(route.getPath()),"multi-stop trip uses a Maps directions link");
        check("1".equals(route.getQueryParameter("api"))&&"driving".equals(route.getQueryParameter("travelmode"))&&"navigate".equals(route.getQueryParameter("dir_action")),"route requests driving guidance");
        check(route.getQueryParameter("origin")==null,"route starts at current location");
        check((GAS_ADDRESS+"|"+STORE_ADDRESS).equals(route.getQueryParameter("waypoints")),"reserved characters and waypoint order survive URL encoding");
        check(HOME_ADDRESS.equals(route.getQueryParameter("destination")),"last stop is the destination");
    }
    /** Makes today's minute eligible only in the emulator; production Save never backdates. */
    private String makeDue(String... addresses) {
        ZonedDateTime now=ZonedDateTime.now();
        long due=now.withSecond(0).withNano(0).toInstant().toEpochMilli();
        Config c=new Config();
        Config.Trip pending=new Config.Trip();
        for(int i=0;i<addresses.length;i++) {
            String id="stop"+i;
            c.locations.add(new Config.Location(id,"Test site "+i,addresses[i]));
            pending.stops.add(id);
        }
        c.defaultHour=now.getHour(); c.defaultMinute=now.getMinute();
        Config.Day today=c.days[now.getDayOfWeek().getValue()-1];
        today.enabled=true;
        today.trips.add(pending);
        Config.save(app,c);
        app.getSharedPreferences("schedule",0).edit().putLong("eligible",due-1000).commit();
        return pending.id;
    }
    private void scheduleAlarm(int request,long delay) {
        PendingIntent alarm=PendingIntent.getBroadcast(app,request,
            new Intent(app,EventReceiver.class).setAction("TEST_DEPART_"+request),
            PendingIntent.FLAG_IMMUTABLE|PendingIntent.FLAG_UPDATE_CURRENT);
        app.getSystemService(AlarmManager.class).setExactAndAllowWhileIdle(
            AlarmManager.RTC_WAKEUP,System.currentTimeMillis()+delay,alarm);
    }
    @Override public void onStart() {
        Bundle result=new Bundle();
        try {
            app=getTargetContext();
            shell("input keyevent KEYCODE_WAKEUP"); shell("wm dismiss-keyguard");
            if("arm_pending".equals(mode)) {
                reset(); Config.save(app,demoPlan());
                startActivitySync(new Intent(app,MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                main(() -> {Engine.refresh(app);MonitorService.start(app);}); pause(1500);
                shell("input keyevent KEYCODE_HOME"); pause(500);
                shell("input keyevent KEYCODE_SLEEP"); pause(700);
                makeDue("Uninstrumented handoff, Portland OR");
                scheduleAlarm(43,8000);
                result.putString("stream","ARMED: pending departure; instrumentation exits before exact alarm fires.\n");
                finish(Activity.RESULT_OK,result); return;
            }
            reset(); testMigration();
            reset(); new PlannerUiSmoke(this).run();
            check(true,"day editor saves and reopens Friday's ordered 7 AM and 3 PM trips");
            reset(); testWeeklyPersistence(); testMapsIntents();
            Activity activity=startActivitySync(new Intent(app,MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            check(activity!=null,"weekly configuration activity launches");
            check(Engine.canSchedule(app),"exact alarms available on emulator");
            main(() -> {Engine.refresh(app);MonitorService.start(app);}); pause(1800);
            NotificationManager nm=app.getSystemService(NotificationManager.class);
            boolean ongoing=false;
            for(android.service.notification.StatusBarNotification n:nm.getActiveNotifications()) {
                if(n.getId()==17&&(n.getNotification().flags&Notification.FLAG_FOREGROUND_SERVICE)!=0) ongoing=true;
            }
            check(ongoing,"unlock monitor has foreground service notification");
            shell("input keyevent KEYCODE_HOME"); pause(500);
            shell("input keyevent KEYCODE_SLEEP"); pause(700);
            check(!MonitorService.unlocked(app),"screen-off device unavailable for navigation");
            String pendingId=makeDue(GAS_ADDRESS,STORE_ADDRESS,HOME_ADDRESS);
            check(Engine.due(app)>0&&HOME_ADDRESS.equals(Engine.dueLocation(app).address),"due multi-stop trip resolves its final destination");
            Engine.skipNext(app);
            check(Engine.due(app)==0&&Engine.hasSkip(app),"skip cancels already pending departure");
            Engine.clearSkip(app);
            check(Engine.due(app)>0,"undo pending skip restores departure");
            main(() -> MonitorService.stop(app)); pause(400);
            app.getSharedPreferences("schedule",0).edit().putString("status","Waiting for test alarm.").commit();
            scheduleAlarm(42,1500);
            long alarmEnd=SystemClock.elapsedRealtime()+25000;
            while(!Config.load(app).status.toLowerCase().contains("pending")&&SystemClock.elapsedRealtime()<alarmEnd) pause(200);
            check(!Config.load(app).handledTrips.contains(pendingId),"locked departure not prematurely handled");
            check(Config.load(app).status.toLowerCase().contains("pending"),"exact alarm receiver retains locked pending trip");
            shell("input keyevent KEYCODE_WAKEUP"); shell("wm dismiss-keyguard");
            long end=SystemClock.elapsedRealtime()+25000;
            while(!Config.load(app).handledTrips.contains(pendingId)&&SystemClock.elapsedRealtime()<end) pause(200);
            Config dispatched=Config.load(app);
            check(dispatched.handledDay==LocalDate.now().toEpochDay()&&dispatched.handledTrips.contains(pendingId),"unlock dispatches the pending trip to the Maps probe");
            pause(2500); // Let the attempt cooldown elapse before checking for a second launch.
            main(() -> MonitorService.start(app)); pause(1500);
            check(Engine.due(app)==0,"recheck suppresses the handled trip");
            String log=shell("logcat -d -s MorningDriveMapsProbe:I '*:S'");
            String expectedRoute=Navigator.intent(Arrays.asList(GAS_ADDRESS,STORE_ADDRESS,HOME_ADDRESS)).getDataString();
            check(log.contains(expectedRoute),"Maps probe receives the full ordered route");
            check(log.split(java.util.regex.Pattern.quote(expectedRoute),-1).length-1==1,"automatic route sent only once");
            main(() -> {Config.setEnabled(app,false);Engine.refresh(app);MonitorService.stop(app);});
            result.putString("stream","\nSUCCESS: "+checks+" checks passed. Emulator uses a Maps intent probe, not real guidance.\n");
            finish(Activity.RESULT_OK,result);
        } catch(Throwable t) {
            result.putString("stream","\nFAIL after "+checks+" checks: "+t+"\n");
            android.util.Log.e("MorningDriveSmoke","Test failed",t);
            finish(Activity.RESULT_CANCELED,result);
        }
    }
}
