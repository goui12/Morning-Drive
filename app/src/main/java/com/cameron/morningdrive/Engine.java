package com.cameron.morningdrive;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import java.text.SimpleDateFormat;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

public final class Engine {
    public static final class Departure {
        public final long time, epochDay;
        public final String tripId;
        public final List<Config.Location> stops;

        private Departure(Schedule.Event event, List<Config.Location> stops) {
            this.time = event.time;
            this.epochDay = event.epochDay;
            this.tripId = event.tripId;
            this.stops = stops;
        }

        List<String> addresses() {
            ArrayList<String> addresses = new ArrayList<>(stops.size());
            for (Config.Location stop : stops) addresses.add(stop.address);
            return addresses;
        }
    }

    static AlarmManager alarms(Context c) { return (AlarmManager)c.getSystemService(Context.ALARM_SERVICE); }
    public static boolean canSchedule(Context c) { return Build.VERSION.SDK_INT<31||alarms(c).canScheduleExactAlarms(); }
    static PendingIntent alarmIntent(Context c) {
        return PendingIntent.getBroadcast(c,1,new Intent(c,EventReceiver.class).setAction("com.cameron.morningdrive.DEPART"),PendingIntent.FLAG_UPDATE_CURRENT|PendingIntent.FLAG_IMMUTABLE);
    }

    private static Schedule.History history(Config v) {
        return new Schedule.History(v.handledDay, v.handledTrips, v.handledTime, v.skipDay, v.skipTrip);
    }

    private static Schedule.Event event(Config v, boolean due) {
        if (!v.enabled || !v.valid()) return null;
        long now = System.currentTimeMillis();
        ZoneId zone = ZoneId.systemDefault();
        Schedule.Entry[][] week = v.entries();
        Schedule.History history = history(v);
        return due ? Schedule.due(now, zone, week, v.defaultHour, v.defaultMinute, v.eligibleAfter, history)
                : Schedule.next(now, zone, week, v.defaultHour, v.defaultMinute, v.eligibleAfter, history);
    }

    private static Departure departure(Config config, Schedule.Event event) {
        if (event == null) return null;
        Config.Trip trip = config.findTrip(event.weekday, event.tripId);
        if (trip == null || trip.stops.isEmpty()) return null;
        ArrayList<Config.Location> stops = new ArrayList<>(trip.stops.size());
        for (String id : trip.stops) {
            Config.Location stop = config.findLocation(id);
            if (stop == null) return null;
            stops.add(stop);
        }
        return new Departure(event, stops);
    }

    public static Departure dueDeparture(Context c) {
        Config config = Config.load(c);
        return departure(config, event(config, true));
    }

    public static long due(Context c) {
        Schedule.Event pending = event(Config.load(c), true);
        return pending == null ? 0 : pending.time;
    }

    public static Config.Location dueLocation(Context c) {
        Departure pending = dueDeparture(c);
        return pending == null ? null : pending.stops.get(pending.stops.size() - 1);
    }

    public static long nextTime(Context c) {
        Schedule.Event next = event(Config.load(c), false);
        return next == null ? 0 : next.time;
    }

    private static String describe(Context c, Departure departure) {
        String format = android.text.format.DateFormat.is24HourFormat(c) ? "EEE, MMM d · HH:mm" : "EEE, MMM d · h:mm a";
        StringBuilder summary = new StringBuilder(new SimpleDateFormat(format, Locale.getDefault()).format(new Date(departure.time)));
        summary.append(" · ");
        for (int i = 0; i < departure.stops.size(); i++) {
            if (i > 0) summary.append(" → ");
            summary.append(departure.stops.get(i).name);
        }
        return summary.toString();
    }

    public static String nextSummary(Context c) {
        Config config = Config.load(c);
        if (!config.enabled) return config.valid() ? "Paused · your weekly schedule is saved" : "Add locations and plan your trips";
        Schedule.Event pending = event(config, true);
        Departure next = departure(config, pending != null ? pending : event(config, false));
        if (next == null) return "No upcoming departure";
        return (pending != null ? "Pending: " : "Next: ") + describe(c, next);
    }

    public static void skipNext(Context c) {
        Config config = Config.load(c);
        if (hasSkip(config)) return;
        Schedule.Event target = event(config, true);
        if (target == null) target = event(config, false);
        Departure skipped = departure(config, target);
        if (skipped == null) return;
        Config.skip(c, skipped.epochDay, skipped.tripId);
        Config.status(c, "Skipped " + describe(c, skipped) + ".");
        refresh(c);
        MonitorService.update(c);
    }

    private static boolean hasSkip(Config config) {
        return Schedule.canUndoSkip(System.currentTimeMillis(), ZoneId.systemDefault(), config.entries(),
                config.defaultHour, config.defaultMinute, config.eligibleAfter, history(config));
    }

    public static boolean hasSkip(Context c) { return hasSkip(Config.load(c)); }

    public static void clearSkip(Context c) {
        Config.skip(c, Long.MIN_VALUE, "");
        Config.status(c, "Skip cancelled. Your weekly schedule is unchanged.");
        refresh(c);
        MonitorService.start(c);
    }

    public static void refresh(Context c) {
        AlarmManager a=alarms(c); a.cancel(alarmIntent(c));
        long next=nextTime(c); if(next==0) return;
        if(!canSchedule(c)) { Config.status(c,"Setup needed: allow Alarms & reminders."); return; }
        try { a.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP,next,alarmIntent(c)); }
        catch(SecurityException e) { Config.status(c,"Alarms permission unavailable. Open setup."); }
    }
}
