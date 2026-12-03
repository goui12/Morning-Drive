package com.cameron.morningdrive;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

public final class RouteUriTest {
    private static int checks;

    public static void main(String[] args) {
        List<String> morning = Arrays.asList("Office & lab", "Job #2");
        List<String> evening = Arrays.asList("Gas + Go", "Épicerie, Main St.", "100 Home Rd");
        check(RouteUri.validationError(morning) == null);
        check(RouteUri.build(morning).equals("https://www.google.com/maps/dir/?api=1&travelmode=driving"
                + "&dir_action=navigate&destination=Job%20%232&waypoints=Office%20%26%20lab"));
        check(RouteUri.build(evening).endsWith("&destination=100%20Home%20Rd&waypoints=Gas%20%2B%20Go%7C%C3%89picerie%2C%20Main%20St."));
        check(RouteUri.build(Collections.singletonList("  100 Main St, OR  ")).equals("google.navigation:q=100%20Main%20St%2C%20OR&mode=d"));
        check(RouteUri.validationError(Arrays.asList("A", "B", "A")) == null);
        check(RouteUri.validationError(Collections.emptyList()) != null);
        check(RouteUri.validationError(Arrays.asList("A", " ")) != null);
        check(RouteUri.validationError(Arrays.asList("A|B", "C")) != null);
        List<String> stops = new ArrayList<>(Collections.nCopies(9, "A"));
        check(RouteUri.validationError(stops) == null);
        stops.add("B");
        check(RouteUri.validationError(stops) != null);

        // The published limit counts encoded URL characters, including the scheme and parameters.
        int budget = 2048 - RouteUri.build(Arrays.asList("A", "B")).length();
        String destination = "B" + String.join("", Collections.nCopies(budget, "a"));
        check(RouteUri.validationError(Arrays.asList("A", destination)) == null);
        check(RouteUri.validationError(Arrays.asList("A", destination + "a")) != null);
        System.out.println(checks + " Google Maps route checks passed.");
    }

    private static void check(boolean result) {
        if (!result) throw new AssertionError("Route check " + (checks + 1) + " failed");
        checks++;
    }
}
