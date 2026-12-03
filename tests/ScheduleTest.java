package com.cameron.morningdrive;

import java.time.*;
import java.util.Collections;
import java.util.HashSet;
import java.util.Arrays;

/** Regression tests require only a JDK; no Android runtime or third-party dependencies. */
public final class ScheduleTest {
    private static int checks;
    private static final ZoneId LA=ZoneId.of("America/Los_Angeles");
    private static final long NONE=Long.MIN_VALUE;
    private static void ok(boolean condition,String message) {
        checks++; if(!condition) throw new AssertionError(message);
    }
    private static long time(String text) { return LocalDateTime.parse(text).atZone(LA).toInstant().toEpochMilli(); }
    private static long day(String text) { return LocalDate.parse(text).toEpochDay(); }
    private static Schedule.Entry[] on(String id) { return new Schedule.Entry[]{new Schedule.Entry(id,false,7,0)}; }
    private static Schedule.Entry[] custom(String id,int hour,int minute) {
        return new Schedule.Entry[]{new Schedule.Entry(id,true,hour,minute)};
    }
    private static Schedule.Entry[][] week() {
        Schedule.Entry[][] w=new Schedule.Entry[7][];
        w[0]=on("airport");w[1]=on("bank");w[2]=on("airport");w[3]=on("bank");w[4]=on("arena");
        return w;
    }
    private static String firstTrip(Schedule.Entry[][] week,long day) {
        if(day==NONE||week==null) return "";
        Schedule.Entry[] entries=week[LocalDate.ofEpochDay(day).getDayOfWeek().getValue()-1];
        return entries==null||entries.length==0?"":entries[0].tripId;
    }
    private static Schedule.History singleTripHistory(Schedule.Entry[][] w,long handled,long skip) {
        return new Schedule.History(handled,Collections.singleton(firstTrip(w,handled)),skip,firstTrip(w,skip));
    }
    private static Schedule.Event due(String now,Schedule.Entry[][] w,long eligible,long handled,long skip) {
        return Schedule.due(time(now),LA,w,7,0,eligible,singleTripHistory(w,handled,skip));
    }
    private static Schedule.Event next(String now,Schedule.Entry[][] w,long eligible,long handled,long skip) {
        return Schedule.next(time(now),LA,w,7,0,eligible,singleTripHistory(w,handled,skip));
    }
    private static void multiTripFriday() {
        Schedule.Entry[][] w=new Schedule.Entry[7][];
        w[4]=new Schedule.Entry[]{new Schedule.Entry("home-via-gas-and-groceries",true,15,0),
                                   new Schedule.Entry("work-via-office",false,7,0)};
        long friday=day("2026-11-20");
        long morning=time("2026-11-20T07:00:00"), afternoon=time("2026-11-20T15:00:00");
        Schedule.History empty=Schedule.History.EMPTY;
        String am=w[4][1].tripId, pm=w[4][0].tripId;
        Schedule.History doneAm=new Schedule.History(friday,Collections.singleton(am),morning,NONE,"");
        Schedule.History donePm=new Schedule.History(friday,Collections.singleton(pm),afternoon,NONE,"");
        Schedule.History doneBoth=new Schedule.History(friday,new HashSet<>(Arrays.asList(am,pm)),afternoon,NONE,"");
        Schedule.History skipAm=new Schedule.History(NONE,Collections.emptySet(),friday,am);
        Schedule.History skipPm=new Schedule.History(friday,Collections.singleton(am),friday,pm);
        ok(Schedule.next(morning-1,LA,w,7,0,0,empty).tripId.equals(am),"earliest future trip regardless of editor order");
        ok(Schedule.due(morning,LA,w,7,0,0,empty).tripId.equals(am),"first departure at seven");
        ok(Schedule.next(morning,LA,w,7,0,0,empty).tripId.equals(pm),"schedule afternoon alarm while morning is pending");
        ok(Schedule.due(afternoon-1,LA,w,7,0,0,empty).tripId.equals(am),"morning pending up to afternoon");
        ok(Schedule.due(afternoon,LA,w,7,0,0,empty).tripId.equals(pm),"late unlock selects afternoon only");
        ok(Schedule.due(morning,LA,w,7,0,0,doneAm)==null,"handling morning consumes that trip");
        ok(Schedule.next(morning-1,LA,w,7,0,0,doneAm).time==afternoon,"rollback after morning preserves afternoon alarm");
        ok(Schedule.due(afternoon,LA,w,7,0,0,doneAm).tripId.equals(pm),"afternoon can follow morning handoff");
        ok(Schedule.due(afternoon,LA,w,7,0,0,donePm)==null,"handling afternoon precludes stale morning fallback");
        ok(Schedule.due(afternoon-1,LA,w,7,0,0,donePm)==null,"rolling clock back after afternoon does not resurrect morning");
        ok(Schedule.due(afternoon,LA,w,7,0,0,doneBoth)==null,"both completed trips stay consumed");
        ok(Schedule.next(afternoon,LA,w,7,0,0,doneBoth).time==time("2026-11-27T07:00:00"),"next week gets new occurrences");
        ok(Schedule.next(morning-1,LA,w,7,0,0,skipAm).time==afternoon,"skipping first trip leaves second alarm");
        ok(Schedule.due(morning,LA,w,7,0,0,skipAm)==null,"skipped trip not due");
        ok(Schedule.canUndoSkip(morning,LA,w,7,0,0,skipAm),"morning skip can be undone while current");
        ok(!Schedule.canUndoSkip(afternoon,LA,w,7,0,0,skipAm),"superseded trip gives up undo slot at next departure");
        ok(Schedule.due(afternoon,LA,w,7,0,0,skipAm).tripId.equals(pm),"skipping morning preserves afternoon handoff");
        ok(Schedule.due(afternoon,LA,w,7,0,0,skipPm)==null,"skipping afternoon does not revive morning");
        ok(Schedule.canUndoSkip(afternoon-1,LA,w,7,0,0,skipPm),"upcoming afternoon skip can be undone");
        ok(Schedule.canUndoSkip(afternoon,LA,w,7,0,0,skipPm),"pending afternoon skip can be undone");
        ok(!Schedule.canUndoSkip(time("2026-11-21T00:00:00"),LA,w,7,0,0,skipPm),"yesterday's skip expires");
        ok(Schedule.due(afternoon,LA,w,7,0,morning+1,empty).tripId.equals(pm),"saving mid-day preserves future afternoon eligibility");
        w[4][1]=new Schedule.Entry(am,true,18,0);
        ok(Schedule.next(morning,LA,w,7,0,morning+1,doneAm).time==afternoon,"moving handled morning trip later preserves other scheduled trips");
        ok(Schedule.due(time("2026-11-20T18:00:00"),LA,w,7,0,morning+1,doneAm)==null,"retiming a handled trip does not launch it twice");
        Schedule.Entry[][] spring=new Schedule.Entry[7][];
        spring[6]=new Schedule.Entry[]{new Schedule.Entry("regular",true,3,30),new Schedule.Entry("shifted",true,2,30)};
        long dst=time("2026-03-08T03:30:00");
        ok(Schedule.next(dst-1,LA,spring,7,0,0,empty).tripId.equals("regular"),"DST gap collision is deterministic for upcoming alarm");
        ok(Schedule.due(dst,LA,spring,7,0,0,empty).tripId.equals("regular"),"same DST collision winner at handoff");
    }
    public static void main(String[] args) {
        Schedule.Entry[][] w=week();
        ok(due("2026-11-16T06:59:59",w,0,NONE,NONE)==null,"before departure");
        Schedule.Event e=due("2026-11-16T07:00:00",w,0,NONE,NONE);
        ok(e!=null&&e.time==time("2026-11-16T07:00:00"),"exact due minute");
        ok(e.tripId.equals("airport")&&e.weekday==0,"Monday airport selection");
        ok(due("2026-11-17T07:01:00",w,0,NONE,NONE).tripId.equals("bank"),"Tuesday bank selection");
        ok(due("2026-11-18T07:01:00",w,0,NONE,NONE).tripId.equals("airport"),"Wednesday airport reuse");
        ok(due("2026-11-19T07:01:00",w,0,NONE,NONE).tripId.equals("bank"),"Thursday bank reuse");
        ok(due("2026-11-20T07:01:00",w,0,NONE,NONE).tripId.equals("arena"),"Friday arena selection");
        ok(due("2026-11-16T07:01:00",w,0,NONE,NONE)!=null,"late unlock stays pending");
        ok(due("2026-11-16T23:59:59",w,0,NONE,NONE)!=null,"pending until midnight");
        ok(due("2026-11-17T00:00:00",w,0,NONE,NONE)==null,"previous day expires at midnight");
        ok(due("2026-11-21T08:00:00",w,0,NONE,NONE)==null,"Saturday off");
        ok(due("2026-11-22T08:00:00",w,0,NONE,NONE)==null,"Sunday off");
        ok(next("2026-11-20T08:00:00",w,0,NONE,NONE).time==time("2026-11-23T07:00:00"),"weekly repeat across weekend");
        ok(due("2026-11-23T07:01:00",w,0,NONE,NONE).tripId.equals("airport"),"next week retains same assignments");
        ok(due("2026-11-16T08:00:00",w,time("2026-11-16T07:00:01"),NONE,NONE)==null,"save or enable excludes earlier departure");
        ok(due("2026-11-16T08:00:00",w,time("2026-11-16T06:59:00"),NONE,NONE)!=null,"saved before time remains eligible");
        ok(due("2026-11-16T08:00:00",w,0,day("2026-11-16"),NONE)==null,"same-day dedup");
        ok(next("2026-11-16T06:00:00",w,0,day("2026-11-16"),NONE).weekday==1,"clock rollback does not repeat handled day");
        ok(due("2026-11-16T08:00:00",w,0,NONE,day("2026-11-16"))==null,"skip pending departure");
        ok(next("2026-11-15T18:00:00",w,0,NONE,day("2026-11-16")).weekday==1,"skip next Monday moves to Tuesday");
        ok(due("2026-11-23T08:00:00",w,0,NONE,day("2026-11-16"))!=null,"skip does not repeat next week");
        ok(due("2026-11-16T08:00:00",w,0,NONE,NONE)!=null,"clearing skip restores pending eligibility");
        Schedule.Entry[][] onlyMonday=new Schedule.Entry[7][];onlyMonday[0]=on("airport");
        ok(next("2026-11-15T18:00:00",onlyMonday,0,NONE,day("2026-11-16")).time==time("2026-11-23T07:00:00"),"one-day plan advances past skipped next week");
        ok(next("2026-11-16T08:00:00",onlyMonday,0,day("2026-11-16"),day("2026-11-23")).time==time("2026-11-30T07:00:00"),"handled today plus skipped next Monday advances fourteen days");
        Schedule.Entry[][] off=new Schedule.Entry[7][];
        ok(next("2026-11-15T18:00:00",off,0,NONE,NONE)==null,"all days off has no next departure");
        ok(due("2026-11-16T08:00:00",off,0,NONE,NONE)==null,"all days off has no pending departure");
        w[1]=custom("bank",8,15);
        ok(due("2026-11-17T08:14:59",w,0,NONE,NONE)==null,"custom time before due");
        ok(due("2026-11-17T08:15:00",w,0,NONE,NONE).time==time("2026-11-17T08:15:00"),"custom time applies to Tuesday");
        ok(due("2026-11-18T07:00:00",w,0,NONE,NONE)!=null,"custom time does not affect Wednesday");
        ok(Schedule.due(time("2026-11-16T06:30:00"),LA,w,6,30,0,Schedule.History.EMPTY)!=null,"default time changes inherited day");
        ok(Schedule.due(time("2026-11-17T06:30:00"),LA,w,6,30,0,Schedule.History.EMPTY)==null,"default time does not override custom day");
        Schedule.Entry[][] sun=new Schedule.Entry[7][];sun[6]=custom("early",2,30);
        ok(Schedule.next(time("2026-03-08T01:00:00"),LA,sun,7,0,0,Schedule.History.EMPTY).time==time("2026-03-08T03:30:00"),"spring DST nonexistent time shifts forward");
        sun[6]=custom("early",1,30);
        long overlap=LocalDate.of(2026,11,1).atTime(1,30).atZone(LA).withEarlierOffsetAtOverlap().toInstant().toEpochMilli();
        ok(Schedule.next(time("2026-11-01T00:00:00"),LA,sun,7,0,0,Schedule.History.EMPTY).time==overlap,"fall DST chooses earlier occurrence");
        ok(Schedule.due(overlap+3600000,LA,sun,7,0,0,singleTripHistory(sun,day("2026-11-01"),NONE))==null,"fall DST cannot launch twice");
        ok(next("2026-12-31T23:00:00",week(),0,NONE,NONE).time==time("2027-01-01T07:00:00"),"year boundary");
        ZoneId ny=ZoneId.of("America/New_York");
        long ny7=LocalDateTime.parse("2026-11-16T07:00:00").atZone(ny).toInstant().toEpochMilli();
        ok(Schedule.due(ny7,ny,week(),7,0,0,Schedule.History.EMPTY)!=null,"new timezone uses local 7 AM");
        w[0]=on("");
        ok(due("2026-11-16T08:00:00",w,0,NONE,NONE)==null,"unassigned day cannot launch");
        w[0]=custom("bad",25,0);
        ok(due("2026-11-16T08:00:00",w,0,NONE,NONE)==null,"invalid time cannot launch");
        ok(Schedule.next(time("2026-11-16T00:00:00"),LA,null,7,0,0,Schedule.History.EMPTY)==null,"missing week safely produces no event");
        multiTripFriday();
        System.out.println("PASS: "+checks+" weekly schedule regression checks");
    }
}
