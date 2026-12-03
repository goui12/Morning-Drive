package com.cameron.morningdrive;

import java.io.UnsupportedEncodingException;
import java.net.URLEncoder;
import java.util.List;

/** Google Maps accepts one destination plus ordered, pipe-separated intermediate stops. */
final class RouteUri {
    private static final int MAX_URL_LENGTH = 2048;

    static String validationError(List<String> addresses) {
        if (addresses == null || addresses.isEmpty()) return "Add a stop to this trip.";
        if (addresses.size() > Config.MAX_STOPS) return "A trip can have up to " + Config.MAX_STOPS + " stops.";
        for (int i = 0; i < addresses.size(); i++) {
            String address = addresses.get(i);
            if (address == null || address.trim().isEmpty()) return "Enter an address for each stop.";
            if (i < addresses.size() - 1 && address.contains("|"))
                return "Remove the | character from stop " + (i + 1) + " so Maps can read the route.";
        }
        if (addresses.size() > 1 && build(addresses).length() > MAX_URL_LENGTH)
            return "This route is too long for Google Maps. Shorten the addresses or use fewer stops.";
        return null;
    }

    static String build(List<String> addresses) {
        int last = addresses.size() - 1;
        String destination = encode(addresses.get(last));
        if (last == 0) return "google.navigation:q=" + destination + "&mode=d";

        StringBuilder waypoints = new StringBuilder();
        for (int i = 0; i < last; i++) {
            if (i > 0) waypoints.append("%7C");
            waypoints.append(encode(addresses.get(i)));
        }
        return "https://www.google.com/maps/dir/?api=1&travelmode=driving&dir_action=navigate"
                + "&destination=" + destination + "&waypoints=" + waypoints;
    }

    private static String encode(String value) {
        try {
            return URLEncoder.encode(value.trim(), "UTF-8").replace("+", "%20");
        } catch (UnsupportedEncodingException impossible) {
            throw new AssertionError(impossible);
        }
    }
}
