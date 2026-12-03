package com.cameron.morningdrive;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Collections;
import java.util.Map;
import java.util.NavigableMap;
import java.util.Set;
import java.util.TreeMap;

/** A repeating local-time plan. Only the latest departure that has come due today can be pending. */
public final class Schedule {
    public static final class Entry {
        public final String tripId;
        public final boolean customTime;
        public final int hour, minute;

        public Entry(String tripId, boolean customTime, int hour, int minute) {
            this.tripId = tripId;
            this.customTime = customTime;
            this.hour = hour;
            this.minute = minute;
        }
    }

    public static final class Event {
        public final long time, epochDay;
        public final int weekday;
        public final String tripId;
        private final int localMinute;

        private Event(LocalDate date, int hour, int minute, ZoneId zone, String tripId) {
            this.time = at(date, hour, minute, zone);
            this.epochDay = date.toEpochDay();
            this.weekday = date.getDayOfWeek().getValue() - 1;
            this.tripId = tripId;
            this.localMinute = hour * 60 + minute;
        }
    }

    public static final class History {
        public static final History EMPTY = new History(Long.MIN_VALUE, Collections.emptySet(), Long.MIN_VALUE, "");
        private final long handledDay, handledTime, skipDay;
        private final Set<String> handledTrips;
        private final String skipTrip;

        public History(long handledDay, Set<String> handledTrips, long skipDay, String skipTrip) {
            this(handledDay, handledTrips, Long.MIN_VALUE, skipDay, skipTrip);
        }

        public History(long handledDay, Set<String> handledTrips, long handledTime, long skipDay, String skipTrip) {
            this.handledDay = handledDay;
            this.handledTime = handledTime;
            this.handledTrips = handledTrips;
            this.skipDay = skipDay;
            this.skipTrip = skipTrip;
        }

        private boolean handled(Event event) {
            // Use the scheduled instant recorded at handoff, even when the trip is later edited.
            return event.epochDay == handledDay && (handledTrips.contains(event.tripId) || event.time <= handledTime);
        }

        private boolean skipped(Event event) {
            return event.epochDay == skipDay && event.tripId.equals(skipTrip);
        }
    }

    public static long at(LocalDate day, int hour, int minute, ZoneId zone) {
        // java.time shifts a nonexistent DST time forward and chooses the earlier offset on overlap.
        return day.atTime(hour, minute).atZone(zone).toInstant().toEpochMilli();
    }

    private static NavigableMap<Long, Event> events(LocalDate day, ZoneId zone, Entry[][] week,
                                                     int defaultHour, int defaultMinute) {
        TreeMap<Long, Event> result = new TreeMap<>();
        int weekday = day.getDayOfWeek().getValue() - 1;
        if (week == null || week.length != 7 || week[weekday] == null) return result;
        for (Entry entry : week[weekday]) {
            if (entry == null || entry.tripId == null || entry.tripId.isEmpty()) continue;
            int hour = entry.customTime ? entry.hour : defaultHour;
            int minute = entry.customTime ? entry.minute : defaultMinute;
            if (hour < 0 || hour > 23 || minute < 0 || minute > 59) continue;
            Event event = new Event(day, hour, minute, zone, entry.tripId);
            // A DST gap can shift two different clock times onto the same instant.
            Event existing = result.get(event.time);
            if (existing == null || existing.localMinute < event.localMinute) result.put(event.time, event);
        }
        return result;
    }

    public static Event due(long now, ZoneId zone, Entry[][] week, int defaultHour, int defaultMinute,
                            long eligibleAfter, History history) {
        LocalDate today = Instant.ofEpochMilli(now).atZone(zone).toLocalDate();
        NavigableMap<Long, Event> events = events(today, zone, week, defaultHour, defaultMinute);
        Map.Entry<Long, Event> latest = events.floorEntry(now);
        if (latest == null) return null;
        Event event = latest.getValue();
        if (event.time < eligibleAfter || history.handled(event) || history.skipped(event)) return null;
        return event;
    }

    public static Event next(long now, ZoneId zone, Entry[][] week, int defaultHour, int defaultMinute,
                             long eligibleAfter, History history) {
        LocalDate today = Instant.ofEpochMilli(now).atZone(zone).toLocalDate();
        // Two weeks also covers a handled departure today plus a skip on the sole enabled weekday next week.
        for (int offset = 0; offset <= 14; offset++) {
            NavigableMap<Long, Event> events = events(today.plusDays(offset), zone, week, defaultHour, defaultMinute);
            for (Event event : events.tailMap(now, false).values()) {
                if (event.time >= eligibleAfter && !history.handled(event) && !history.skipped(event)) return event;
            }
        }
        return null;
    }

    public static boolean canUndoSkip(long now, ZoneId zone, Entry[][] week, int defaultHour, int defaultMinute,
                                      long eligibleAfter, History history) {
        LocalDate today = Instant.ofEpochMilli(now).atZone(zone).toLocalDate();
        if (history.skipDay < today.toEpochDay() || history.skipDay > today.plusDays(14).toEpochDay()) return false;
        LocalDate skippedDate = LocalDate.ofEpochDay(history.skipDay);
        NavigableMap<Long, Event> events = events(skippedDate, zone, week, defaultHour, defaultMinute);
        for (Event event : events.values()) {
            if (history.skipped(event) && event.time >= eligibleAfter && !history.handled(event)) {
                // A skipped morning trip is still undoable while pending, then the afternoon trip takes over.
                Long following = events.higherKey(event.time);
                return following == null || following > now;
            }
        }
        return false;
    }
}
