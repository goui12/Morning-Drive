package com.cameron.morningdrive;

import android.content.Context;
import android.content.SharedPreferences;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.format.TextStyle;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;

/** A saved weekly plan. Live departure history is kept apart from editable drafts. */
public final class Config {
    public static final int MAX_STOPS = 9;
    private static final int PLAN_VERSION = 3;

    public static final class Location {
        public String id, name, address;
        public Location(String id, String name, String address) {
            this.id = id;
            this.name = name;
            this.address = address;
        }
    }

    public static final class Trip {
        public String id;
        public boolean customTime;
        public int hour = 7, minute = 0;
        public final ArrayList<String> stops = new ArrayList<>();

        public Trip() { this(UUID.randomUUID().toString()); }
        private Trip(String id) { this.id = id; }
        public Trip(Trip original) {
            this(original.id);
            customTime = original.customTime;
            hour = original.hour;
            minute = original.minute;
            stops.addAll(original.stops);
        }
    }

    public static final class Day {
        public boolean enabled;
        public final ArrayList<Trip> trips = new ArrayList<>();

        public Day() {}
        public Day(Day original) {
            enabled = original.enabled;
            for (Trip trip : original.trips) trips.add(new Trip(trip));
        }
    }

    public ArrayList<Location> locations = new ArrayList<>();
    public Day[] days = new Day[7];
    public int defaultHour = 7, defaultMinute = 0;
    public boolean enabled;
    public long eligibleAfter = Long.MAX_VALUE, handledDay = Long.MIN_VALUE, skipDay = Long.MIN_VALUE;
    public long handledTime = Long.MIN_VALUE;
    public Set<String> handledTrips = new HashSet<>();
    public String skipTrip = "";
    public String status = "Add locations and trips, then save your week.";

    public Config() { for (int i = 0; i < days.length; i++) days[i] = new Day(); }

    static SharedPreferences prefs(Context c) { return c.getSharedPreferences("schedule", Context.MODE_PRIVATE); }

    public Location findLocation(String id) {
        if (id == null) return null;
        for (Location place : locations) if (place != null && id.equals(place.id)) return place;
        return null;
    }

    public Trip findTrip(int weekday, String tripId) {
        if (weekday < 0 || weekday >= days.length || tripId == null) return null;
        for (Trip trip : days[weekday].trips) if (tripId.equals(trip.id)) return trip;
        return null;
    }

    private static boolean text(String value) { return value != null && !value.trim().isEmpty(); }
    static boolean time(int h, int m) { return h >= 0 && h < 24 && m >= 0 && m < 60; }

    public boolean hasEnabledDays() {
        if (days != null) for (Day day : days) if (day != null && day.enabled) return true;
        return false;
    }

    public String dayValidationError(int weekday, Day day) {
        String name = DayOfWeek.of(weekday + 1).getDisplayName(TextStyle.FULL, Locale.getDefault());
        if (day == null) return "Missing plan for " + name + ".";
        if (day.enabled && day.trips.isEmpty()) return "Add a trip for " + name + " or turn the day off.";
        HashSet<String> ids = new HashSet<>();
        HashSet<Integer> times = new HashSet<>();
        for (Trip trip : day.trips) {
            if (trip == null || !text(trip.id) || !ids.add(trip.id)) return "Each trip on " + name + " needs its own ID.";
            int hour = trip.customTime ? trip.hour : defaultHour;
            int minute = trip.customTime ? trip.minute : defaultMinute;
            if (!time(hour, minute)) return "Choose a valid departure time for " + name + ".";
            if (day.enabled && !times.add(hour * 60 + minute)) return "Two trips on " + name + " start at the same time. Add the stops to one trip or change a departure time.";
            if (trip.stops.isEmpty()) return "Add at least one stop to each trip on " + name + ".";
            if (trip.stops.size() > MAX_STOPS) return "Use at most " + MAX_STOPS + " stops per trip on " + name + ".";
            ArrayList<String> addresses = new ArrayList<>();
            for (String id : trip.stops) {
                Location location = findLocation(id);
                if (location == null) return "Choose a saved location for every stop on " + name + ".";
                addresses.add(location.address);
            }
            if (addresses.size() > 1) {
                String error = RouteUri.validationError(addresses);
                if (error != null) return name + ": " + error;
            }
        }
        return null;
    }

    public String validationError() {
        if (!time(defaultHour, defaultMinute)) return "Choose a valid usual departure time.";
        if (days == null || days.length != 7) return "Choose a plan for all seven weekdays.";
        if (locations == null) return "Add your saved locations again.";
        HashSet<String> ids = new HashSet<>();
        for (Location place : locations) {
            if (place == null || !text(place.id) || !ids.add(place.id)) return "Each saved location needs its own ID.";
            if (!text(place.name) || !text(place.address)) return "Give each saved location a name and an address.";
        }
        for (int i = 0; i < days.length; i++) {
            String error = dayValidationError(i, days[i]);
            if (error != null) return error;
        }
        return null;
    }

    public boolean planValid() { return validationError() == null; }
    public boolean valid() { return planValid() && hasEnabledDays(); }

    Schedule.Entry[][] entries() {
        Schedule.Entry[][] week = new Schedule.Entry[days.length][];
        for (int i = 0; i < days.length; i++) {
            Day day = days[i];
            week[i] = new Schedule.Entry[day.enabled ? day.trips.size() : 0];
            for (int j = 0; j < week[i].length; j++) {
                Trip trip = day.trips.get(j);
                week[i][j] = new Schedule.Entry(trip.id, trip.customTime, trip.hour, trip.minute);
            }
        }
        return week;
    }

    public static JSONObject dayJson(Day day) throws JSONException {
        JSONArray trips = new JSONArray();
        for (Trip trip : day.trips) {
            trips.put(new JSONObject().put("id", trip.id).put("custom", trip.customTime)
                    .put("hour", trip.hour).put("minute", trip.minute).put("stops", new JSONArray(trip.stops)));
        }
        return new JSONObject().put("enabled", day.enabled).put("trips", trips);
    }

    public static Day readDay(JSONObject value) throws JSONException {
        Day day = new Day();
        day.enabled = value.getBoolean("enabled");
        JSONArray trips = value.getJSONArray("trips");
        for (int i = 0; i < trips.length(); i++) {
            JSONObject row = trips.getJSONObject(i);
            Trip trip = new Trip(row.getString("id"));
            trip.customTime = row.getBoolean("custom");
            trip.hour = row.getInt("hour");
            trip.minute = row.getInt("minute");
            JSONArray stops = row.getJSONArray("stops");
            for (int j = 0; j < stops.length(); j++) trip.stops.add(stops.getString(j));
            day.trips.add(trip);
        }
        return day;
    }

    static JSONObject plan(Config v) throws JSONException {
        JSONObject root = new JSONObject().put("version", PLAN_VERSION).put("defaultHour", v.defaultHour)
                .put("defaultMinute", v.defaultMinute);
        JSONArray places = new JSONArray(), week = new JSONArray();
        for (Location place : v.locations) places.put(new JSONObject().put("id", place.id)
                .put("name", place.name.trim()).put("address", place.address.trim()));
        for (Day day : v.days) week.put(dayJson(day));
        return root.put("locations", places).put("days", week);
    }

    // v1/v2 had a single departure per weekday. Its stable ID ties the old day-only
    // history to that trip, so a new trip on that date remains independently eligible.
    private static Trip legacyTrip(int weekday, String location) {
        Trip trip = new Trip("legacy-day-" + weekday);
        trip.stops.add(location);
        return trip;
    }

    private void readSingleDestination(SharedPreferences p, String address) {
        locations.add(new Location("legacy", "Saved location", address));
        defaultHour = p.getInt("hour", 7);
        defaultMinute = p.getInt("minute", 0);
        int mask = p.getInt("days", 31);
        for (int i = 0; i < days.length; i++) {
            days[i].enabled = (mask & (1 << i)) != 0;
            days[i].trips.add(legacyTrip(i, "legacy"));
        }
    }

    private void readWeeklyPlan(JSONObject root, int version) throws JSONException {
        defaultHour = root.getInt("defaultHour");
        defaultMinute = root.getInt("defaultMinute");
        JSONArray places = root.getJSONArray("locations");
        for (int i = 0; i < places.length(); i++) {
            JSONObject place = places.getJSONObject(i);
            locations.add(new Location(place.getString("id"), place.getString("name"), place.getString("address")));
        }
        JSONArray week = root.getJSONArray("days");
        if (week.length() != 7) throw new IllegalArgumentException("Invalid week");
        for (int i = 0; i < days.length; i++) {
            JSONObject row = week.getJSONObject(i);
            if (version == PLAN_VERSION) {
                days[i] = readDay(row);
            } else {
                Day day = days[i];
                day.enabled = row.getBoolean("enabled");
                String location = row.optString("location", "");
                if (!day.enabled && findLocation(location) == null) continue;
                Trip trip = legacyTrip(i, location);
                trip.customTime = row.getBoolean("custom");
                trip.hour = row.getInt("hour");
                trip.minute = row.getInt("minute");
                // v2 ignored an invalid override on a disabled day.
                if (!day.enabled && !time(trip.hour, trip.minute)) trip.customTime = false;
                day.trips.add(trip);
            }
        }
    }

    private String oldTripOn(long epochDay) {
        if (epochDay == Long.MIN_VALUE) return "";
        Day day = days[LocalDate.ofEpochDay(epochDay).getDayOfWeek().getValue() - 1];
        return day.trips.isEmpty() ? "" : day.trips.get(0).id;
    }

    private void migrateHistoryAndPlan(SharedPreferences p) throws JSONException {
        String handled = oldTripOn(handledDay);
        if (text(handled)) handledTrips.add(handled);
        skipTrip = oldTripOn(skipDay);
        if (skipTrip.isEmpty()) skipDay = Long.MIN_VALUE;
        if (!p.edit().putString("weeklyPlan", plan(this).toString())
                .putStringSet("handledTrips", new HashSet<>(handledTrips))
                .putLong("skip", skipDay).putString("skipTrip", skipTrip).commit()) {
            enabled = false;
            status = "Unable to save the upgraded schedule. Reopen Morning Drive to try again.";
        }
    }

    public static synchronized Config load(Context c) {
        SharedPreferences p = prefs(c);
        Config v = new Config();
        v.enabled = p.getBoolean("enabled", false);
        v.eligibleAfter = p.getLong("eligible", Long.MAX_VALUE);
        v.handledDay = p.getLong("handled", Long.MIN_VALUE);
        v.skipDay = p.getLong("skip", Long.MIN_VALUE);
        v.status = p.getString("status", v.status);
        String saved = p.getString("weeklyPlan", null);
        try {
            int version = 1;
            if (saved == null) {
                String address = p.getString("address", "");
                if (!text(address)) return v;
                v.readSingleDestination(p, address);
            } else {
                JSONObject root = new JSONObject(saved);
                version = root.getInt("version");
                if (version != 2 && version != PLAN_VERSION) throw new IllegalArgumentException("Unknown plan version");
                v.readWeeklyPlan(root, version);
            }
            if (!v.planValid()) throw new IllegalArgumentException("Invalid saved plan");
            if (version < PLAN_VERSION) {
                v.migrateHistoryAndPlan(p);
            } else {
                v.handledTime = p.getLong("handledTime", Long.MIN_VALUE);
                v.handledTrips.addAll(p.getStringSet("handledTrips", Collections.emptySet()));
                v.skipTrip = p.getString("skipTrip", "");
            }
        } catch (JSONException | IllegalArgumentException e) {
            v = new Config();
            v.status = "Saved plan could not be read. Please configure your week again.";
        }
        return v;
    }

    public static void save(Context c, Config draft) { save(c, draft, true); }
    public static synchronized void save(Context c, Config draft, boolean activate) {
        String error = draft == null ? "Missing schedule." : draft.validationError();
        if (error != null) throw new IllegalArgumentException(error);
        try {
            boolean assigned = draft.hasEnabledDays();
            boolean active = assigned && activate;
            String status = active ? "Week saved. This schedule repeats until changed."
                    : assigned ? "Week saved. Finish setup, then tap Enable." : "Locations saved. Add a trip to start automation.";
            // A departure may have launched while the editor was open.
            if (!prefs(c).edit().putString("weeklyPlan", plan(draft).toString()).putBoolean("enabled", active)
                    .putLong("eligible", System.currentTimeMillis()).putString("status", status).commit())
                throw new IllegalStateException("Unable to save schedule");
        } catch (JSONException e) { throw new IllegalArgumentException("Unable to save schedule", e); }
    }

    public static void setEnabled(Context c, boolean enabled) {
        if (enabled && !load(c).valid()) throw new IllegalArgumentException("Add a trip to at least one day first.");
        SharedPreferences.Editor editor = prefs(c).edit().putBoolean("enabled", enabled);
        if (enabled) editor.putLong("eligible", System.currentTimeMillis());
        editor.putString("status", enabled ? "Automation enabled. Waiting for your next departure."
                : "Paused. Your saved week is unchanged.").commit();
    }

    static void status(Context c, String text) { prefs(c).edit().putString("status", text).apply(); }

    static synchronized void handled(Context c, long day, String tripId, long scheduledTime) {
        SharedPreferences p = prefs(c);
        Set<String> trips = new HashSet<>();
        if (p.getLong("handled", Long.MIN_VALUE) == day) {
            trips.addAll(p.getStringSet("handledTrips", Collections.emptySet()));
            scheduledTime = Math.max(scheduledTime, p.getLong("handledTime", Long.MIN_VALUE));
        }
        trips.add(tripId);
        p.edit().putLong("handled", day).putStringSet("handledTrips", trips).putLong("handledTime", scheduledTime)
                .putString("status", "Navigation request sent to Google Maps.").commit();
    }

    static synchronized void skip(Context c, long day, String tripId) {
        prefs(c).edit().putLong("skip", day).putString("skipTrip", tripId).commit();
    }
}
