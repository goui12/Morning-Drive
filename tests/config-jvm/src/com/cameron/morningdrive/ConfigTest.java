package com.cameron.morningdrive;

import android.content.*;
import java.time.*;
import java.util.*;

/** Runs the production Config source against host-only preferences and JSON. */
public final class ConfigTest {
    static final class MemoryPrefs implements SharedPreferences {
        final Map<String,Object> values=new HashMap<>();
        int commits;
        boolean failNext;
        @SuppressWarnings("unchecked")
        public synchronized Set<String> getStringSet(String k,Set<String> d){return (Set<String>)values.getOrDefault(k,d);}
        public synchronized String getString(String k,String d){Object v=values.get(k);return v==null?d:(String)v;}
        public synchronized int getInt(String k,int d){Object v=values.get(k);return v==null?d:(Integer)v;}
        public synchronized long getLong(String k,long d){Object v=values.get(k);return v==null?d:(Long)v;}
        public synchronized boolean getBoolean(String k,boolean d){Object v=values.get(k);return v==null?d:(Boolean)v;}
        public Editor edit(){return new Editor(){
            final Map<String,Object> pending=new HashMap<>();boolean clear;
            public Editor putStringSet(String k,Set<String> v){pending.put(k,new HashSet<>(v));return this;}
            public Editor putString(String k,String v){pending.put(k,v);return this;}
            public Editor putInt(String k,int v){pending.put(k,v);return this;}
            public Editor putLong(String k,long v){pending.put(k,v);return this;}
            public Editor putBoolean(String k,boolean v){pending.put(k,v);return this;}
            public Editor clear(){clear=true;return this;}
            public boolean commit(){synchronized(MemoryPrefs.this){commits++;if(failNext){failNext=false;return false;}if(clear)values.clear();values.putAll(pending);return true;}}
            public void apply(){commit();}
        };}
    }
    static final class TestContext extends Context {
        final MemoryPrefs prefs=new MemoryPrefs();
        public SharedPreferences getSharedPreferences(String name,int mode){if(!name.equals("schedule"))throw new AssertionError("Unexpected preference store");return prefs;}
    }
    static int checks;
    static void ok(boolean yes,String label){checks++;if(!yes)throw new AssertionError(label);}
    static void rejected(Runnable action,String label){boolean caught=false;try{action.run();}catch(IllegalArgumentException e){caught=true;}ok(caught,label);}
    static Config locations() {
        Config c=new Config();
        c.locations.add(new Config.Location("airport","Airport","7000 Airport Way, Portland OR"));
        c.locations.add(new Config.Location("bank","Bank","100 Main Street, Portland OR"));
        c.locations.add(new Config.Location("arena","Arena","1 Center Court, Portland OR"));
        return c;
    }
    static Config.Trip trip(String... stops) {
        Config.Trip trip=new Config.Trip();
        trip.stops.addAll(Arrays.asList(stops));
        return trip;
    }
    static Config active() {
        Config c=locations();String[] ids={"airport","bank","airport","bank","arena"};
        for(int i=0;i<5;i++){c.days[i].enabled=true;c.days[i].trips.add(trip(ids[i]));}
        return c;
    }
    static void testWeeklyMigration() throws Exception {
        TestContext context=new TestContext();
        long monday=LocalDate.of(2026,12,7).toEpochDay();
        org.json.JSONArray locations=new org.json.JSONArray();
        locations.put(new org.json.JSONObject().put("id","office").put("name","Office").put("address","400 Main St"));
        org.json.JSONArray week=new org.json.JSONArray();
        for(int i=0;i<7;i++){
            week.put(new org.json.JSONObject().put("enabled",i<3).put("location",i<4?"office":"")
                    .put("custom",i==1).put("hour",7).put("minute",15));
        }
        String oldPlan=new org.json.JSONObject().put("version",2).put("defaultHour",6).put("defaultMinute",30)
                .put("locations",locations).put("days",week).toString();
        context.prefs.edit().putString("weeklyPlan",oldPlan).putBoolean("enabled",true)
                .putLong("eligible",42L).putLong("handled",monday).putLong("skip",monday+1).commit();

        context.prefs.failNext=true;
        ok(!Config.load(context).enabled&&context.prefs.getString("weeklyPlan","").equals(oldPlan),
                "failed weekly migration keeps original plan available for retry");
        Config upgraded=Config.load(context);
        Config.Trip first=upgraded.days[0].trips.get(0), second=upgraded.days[1].trips.get(0);
        ok(upgraded.enabled&&upgraded.valid()&&upgraded.eligibleAfter==42L,"v2 automation and eligibility survive upgrade");
        ok(first.stops.equals(Arrays.asList("office"))&&!first.customTime,"v2 location becomes one stop at usual time");
        ok(second.customTime&&second.hour==7&&second.minute==15,"v2 custom time becomes trip override");
        ok(!upgraded.days[3].enabled&&upgraded.days[3].trips.get(0).stops.contains("office"),"v2 disabled planned day retained");
        ok(upgraded.days[4].trips.isEmpty()&&!upgraded.days[4].enabled,"unassigned v2 day remains empty");
        ok(upgraded.handledDay==monday&&upgraded.handledTrips.equals(Collections.singleton(first.id)),
                "v2 duplicate protection migrates to the handled trip");
        ok(upgraded.skipDay==monday+1&&upgraded.skipTrip.equals(second.id),"v2 skip migrates to only the selected trip");
        int commits=context.prefs.commits;
        Config again=Config.load(context);
        ok(context.prefs.commits==commits&&again.findTrip(0,first.id)!=null&&again.findTrip(1,second.id)!=null,
                "stable migrated IDs and history survive subsequent loads");
        Config.Trip afternoon=trip("office");afternoon.customTime=true;afternoon.hour=15;
        again.days[0].trips.add(afternoon);
        Config.save(context,again);
        Config saved=Config.load(context);
        ok(!saved.handledTrips.contains(afternoon.id)&&saved.handledTrips.contains(first.id),
                "editing an upgraded day does not mark its new trip handled");
    }

    static void testRoutes() {
        TestContext context=new TestContext();
        Config config=active();
        Config.Day friday=config.days[4];
        Config.Trip morning=friday.trips.get(0);
        morning.stops.add(0,"bank");
        Config.Trip afternoon=trip("airport","bank","arena");
        afternoon.customTime=true;afternoon.hour=15;
        friday.trips.add(afternoon);
        Config.save(context,config);
        Config next=Config.load(context);
        ok(next.days[4].trips.size()==2&&next.days[4].trips.get(1).id.equals(afternoon.id),
                "independent Friday departures retain order and identities");
        ok(next.findTrip(4,morning.id).stops.equals(Arrays.asList("bank","arena")),"morning route retains both stops");
        ok(next.findTrip(4,afternoon.id).stops.equals(Arrays.asList("airport","bank","arena")),
                "afternoon route retains both waypoints and destination");
        ok(next.entries()[4].length==2&&next.entries()[5].length==0,"only enabled routes become scheduler entries");
        Config.Day copy=new Config.Day(friday);
        copy.trips.get(1).stops.clear();
        ok(afternoon.stops.size()==3&&friday.trips.size()==2,"editing a day copy cannot mutate another day or its route");
        Config.handled(context,123L,morning.id,1230123L);
        Config.handled(context,123L,afternoon.id,1234567L);
        Config.handled(context,123L,morning.id,1230123L);
        ok(Config.load(context).handledTrips.equals(new HashSet<>(Arrays.asList(morning.id,afternoon.id))),
                "same-day launches accumulate by trip ID and repeated recording is idempotent");
        ok(Config.load(context).handledTime==1234567L,"most recent scheduled instant is stable even if an older trip is recorded again");
        Config.handled(context,124L,morning.id,1240123L);
        ok(Config.load(context).handledDay==124L&&Config.load(context).handledTrips.equals(Collections.singleton(morning.id)),
                "new date starts fresh handled history");
        Config.skip(context,124L,afternoon.id);
        Config.skip(context,Long.MIN_VALUE,"");
        ok(Config.load(context).skipDay==Long.MIN_VALUE&&Config.load(context).skipTrip.isEmpty(),"undo clears skip date and trip identity");
        afternoon.hour=config.defaultHour;
        ok(config.validationError().contains("same time"),"custom trip at usual departure time gets actionable conflict message");
        rejected(()->Config.save(context,config),"duplicate effective times cannot be saved");
        friday.enabled=false;
        ok(config.planValid(),"disabled day can retain times that conflict until re-enabled");
        friday.enabled=true;afternoon.hour=15;
        afternoon.id=morning.id;
        rejected(()->Config.save(context,config),"duplicate trip IDs on the same weekday rejected");
        afternoon.id="afternoon";afternoon.stops.clear();
        rejected(()->Config.save(context,config),"empty trips cannot be saved");
        for(int i=0;i<Config.MAX_STOPS;i++)afternoon.stops.add("arena");
        ok(config.planValid(),"maximum stop count supported, including repeated visits");
        afternoon.stops.add("bank");
        rejected(()->Config.save(context,config),"routes above provider limit rejected");
        afternoon.stops.clear();afternoon.stops.add("airport");afternoon.stops.add("arena");
        config.findLocation("airport").address="Main | Branch";
        rejected(()->Config.save(context,config),"invalid waypoint rejected before schedule activation");
        afternoon.stops.remove(1);
        ok(config.planValid(),"legacy single destinations permit the full address");
        friday.trips.clear();
        rejected(()->Config.save(context,config),"enabled day must have at least one trip");
    }

    public static void main(String[] args) throws Exception {
        testWeeklyMigration();
        testRoutes();
        TestContext fresh=new TestContext();Config empty=Config.load(fresh);
        ok(empty.locations.isEmpty()&&!empty.enabled&&!empty.hasEnabledDays(),"new install is paused with no trips");
        ok(empty.planValid()&&!empty.valid(),"empty plan can be stored but cannot run");
        TestContext old=new TestContext();old.prefs.edit().putString("address","Old work address")
                .putInt("hour",6).putInt("minute",45).putInt("days",21).putBoolean("enabled",true)
                .putLong("eligible",123456L).putLong("handled",20000L).putLong("skip",20001L).commit();
        Config migrated=Config.load(old);
        ok(migrated.locations.size()==1&&migrated.locations.get(0).name.equals("Saved location"),"migration creates one named location");
        ok(migrated.findLocation("legacy").address.equals("Old work address"),"migration preserves address");
        ok(migrated.defaultHour==6&&migrated.defaultMinute==45,"migration preserves departure time");
        ok(migrated.days[0].enabled&&!migrated.days[1].enabled&&migrated.days[2].enabled&&!migrated.days[3].enabled&&migrated.days[4].enabled&&!migrated.days[5].enabled&&!migrated.days[6].enabled,"migration preserves weekday mask");
        ok(migrated.days[0].trips.get(0).stops.get(0).equals("legacy")&&!migrated.days[0].trips.get(0).customTime,"migration uses shared default time");
        ok(migrated.enabled&&migrated.valid(),"migration remains enabled");
        ok(migrated.eligibleAfter==123456L&&migrated.handledDay==20000L&&migrated.skipDay==20001L,"migration preserves runtime state");
        ok(old.prefs.getString("weeklyPlan","").contains("\"version\":3"),"migration persists schema version");
        int afterMigration=old.prefs.commits;Config second=Config.load(old);
        ok(old.prefs.commits==afterMigration&&second.locations.size()==1,"repeated load does not remigrate or duplicate place");
        ok(second.handledDay==20000L&&second.days[4].enabled,"repeated load preserves migrated state");
        TestContext preemptive=new TestContext();Config places=locations();
        places.locations.get(0).name="  Airport  ";places.locations.get(0).address="  7000 Airport Way, Portland OR  ";
        Config.save(preemptive,places);Config stored=Config.load(preemptive);
        ok(stored.locations.size()==3&&!stored.enabled,"preemptive locations save without enabling trips");
        ok(stored.locations.get(0).name.equals("Airport")&&stored.locations.get(0).address.equals("7000 Airport Way, Portland OR"),"saved text is trimmed");
        rejected(()->Config.setEnabled(preemptive,true),"empty weekly schedule cannot be enabled");
        Config assigned=active();assigned.defaultHour=6;assigned.defaultMinute=30;
        assigned.days[1].trips.get(0).customTime=true;assigned.days[1].trips.get(0).hour=8;assigned.days[1].trips.get(0).minute=15;
        long before=System.currentTimeMillis();Config.save(preemptive,assigned,false);Config paused=Config.load(preemptive);
        ok(!paused.enabled&&paused.valid(),"missing setup persists assigned plan safely paused");
        ok(paused.days[1].trips.get(0).customTime&&paused.days[1].trips.get(0).hour==8&&paused.days[1].trips.get(0).minute==15,"per-day override roundtrips");
        ok(paused.defaultHour==6&&paused.defaultMinute==30&&!paused.days[0].trips.get(0).customTime,"shared default roundtrips separately");
        ok(paused.days[0].trips.get(0).stops.get(0).equals("airport")&&paused.days[1].trips.get(0).stops.get(0).equals("bank")&&paused.days[2].trips.get(0).stops.get(0).equals("airport")&&paused.days[4].trips.get(0).stops.get(0).equals("arena"),"weekday destination assignments roundtrip");
        ok(paused.eligibleAfter>=before&&paused.eligibleAfter<=System.currentTimeMillis(),"save excludes prior departures using current time");
        ZoneId zone=ZoneId.of("America/Los_Angeles");long monday=LocalDateTime.parse("2026-11-16T06:30:00").atZone(zone).toInstant().toEpochMilli();
        long tuesday=LocalDateTime.parse("2026-11-17T08:15:00").atZone(zone).toInstant().toEpochMilli();
        ok(Schedule.due(monday,zone,paused.entries(),paused.defaultHour,paused.defaultMinute,0,Schedule.History.EMPTY).tripId.equals(paused.days[0].trips.get(0).id),"saved default reaches scheduler");
        ok(Schedule.due(tuesday,zone,paused.entries(),paused.defaultHour,paused.defaultMinute,0,Schedule.History.EMPTY).tripId.equals(paused.days[1].trips.get(0).id),"saved override reaches scheduler");
        Config.setEnabled(preemptive,true);ok(Config.load(preemptive).enabled,"valid saved week can be enabled");
        String stable=preemptive.prefs.getString("weeklyPlan","");Config.setEnabled(preemptive,false);
        ok(!Config.load(preemptive).enabled&&stable.equals(preemptive.prefs.getString("weeklyPlan","")),"disable preserves all saved plan data");
        Config draft=Config.load(preemptive);draft.locations.get(0).name="Unsaved rename";draft.days[0].enabled=false;
        Config independent=Config.load(preemptive);
        ok(independent.locations.get(0).name.equals("Airport")&&independent.days[0].enabled,"editing loaded draft is isolated until save");
        ok(independent.locations!=draft.locations&&independent.days!=draft.days&&independent.days[1]!=draft.days[1],"load returns independent collections and day objects");
        Config.handled(preemptive,21000L,"drive",1234567L);Config.skip(preemptive,21001L,"errands");
        draft.handledDay=Long.MIN_VALUE;draft.skipDay=Long.MIN_VALUE;Config.save(preemptive,draft);
        Config applied=Config.load(preemptive);
        ok(applied.handledDay==21000L&&applied.handledTrips.contains("drive")&&applied.skipDay==21001L&&applied.skipTrip.equals("errands"),"stale draft cannot undo live handled or skipped state");
        ok(applied.enabled&&!applied.days[0].enabled&&applied.locations.get(0).name.equals("Unsaved rename"),"save commits entire edited plan and enables valid week");
        draft.locations.get(0).name="Changed after save";
        ok(Config.load(preemptive).locations.get(0).name.equals("Unsaved rename"),"post-save draft mutation cannot alter persistence");
        String beforeInvalid=preemptive.prefs.getString("weeklyPlan","");
        Config bad=active();bad.days[0].trips.get(0).stops.set(0,"missing");
        rejected(()->Config.save(preemptive,bad),"invalid enabled assignment is rejected");
        ok(beforeInvalid.equals(preemptive.prefs.getString("weeklyPlan","")),"rejected save leaves prior plan intact");
        Config duplicate=active();duplicate.locations.get(1).id="airport";
        rejected(()->Config.save(preemptive,duplicate),"duplicate location IDs rejected");
        Config blank=active();blank.locations.get(1).name="  ";
        rejected(()->Config.save(preemptive,blank),"blank location name rejected");
        Config badTime=active();badTime.days[0].trips.get(0).customTime=true;badTime.days[0].trips.get(0).hour=24;
        rejected(()->Config.save(preemptive,badTime),"invalid custom time rejected");
        Config badDefault=active();badDefault.defaultMinute=60;
        rejected(()->Config.save(preemptive,badDefault),"invalid default time rejected");
        Config shortWeek=active();shortWeek.days=new Config.Day[2];
        rejected(()->Config.save(preemptive,shortWeek),"incomplete week rejected");
        rejected(()->Config.save(preemptive,null),"null plan rejected");
        TestContext failed=new TestContext();failed.prefs.failNext=true;boolean failure=false;
        try{Config.save(failed,active());}catch(IllegalStateException expected){failure=true;}
        ok(failure,"failed preference commit is reported");
        TestContext corrupt=new TestContext();corrupt.prefs.edit().putString("weeklyPlan","broken json").putBoolean("enabled",true).commit();
        Config safe=Config.load(corrupt);
        ok(!safe.enabled&&!safe.valid()&&safe.status.contains("could not be read"),"corrupt plan fails safely paused");
        ok(corrupt.prefs.getString("weeklyPlan","").equals("broken json"),"corrupt original data not overwritten by load");
        TestContext unknown=new TestContext();unknown.prefs.edit().putString("weeklyPlan","{\"version\":99}").putBoolean("enabled",true).commit();
        ok(!Config.load(unknown).enabled,"unknown schema fails safely paused");
        System.out.println("PASS: "+checks+" Config migration and persistence checks (actual Config.java; in-memory Android facades; host org.json)");
    }
}
