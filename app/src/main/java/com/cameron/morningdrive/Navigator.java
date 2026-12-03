package com.cameron.morningdrive;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.net.Uri;
import android.widget.Toast;
import java.util.Collections;
import java.util.List;

public final class Navigator {
    static Intent intent(List<String> addresses) {
        String error = RouteUri.validationError(addresses);
        if (error != null) throw new IllegalArgumentException(error);
        return new Intent(Intent.ACTION_VIEW, Uri.parse(RouteUri.build(addresses)))
                .setPackage("com.google.android.apps.maps");
    }

    public static void test(Activity activity, String address) {
        test(activity, Collections.singletonList(address));
    }

    public static void test(Activity activity, List<String> addresses) {
        try {
            activity.startActivity(intent(addresses));
        } catch (IllegalArgumentException e) {
            Toast.makeText(activity, e.getMessage(), Toast.LENGTH_LONG).show();
        } catch (ActivityNotFoundException e) {
            Toast.makeText(activity, "Install or enable Google Maps first.", Toast.LENGTH_LONG).show();
        } catch (SecurityException e) {
            Toast.makeText(activity, "Google Maps could not be opened.", Toast.LENGTH_LONG).show();
        }
    }
}
