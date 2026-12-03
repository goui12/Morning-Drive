# Morning Drive 3.0

A simple repeating weekly commute planner for Android. Plan several departures on the same weekday and give each trip an ordered list of stops. Google Maps opens the route from your current location. Built for a Samsung Galaxy S25; Android 8.0 or later is supported.

**[Download the latest signed release APK](https://github.com/goui12/Morning-Drive/releases/latest/download/Morning_Drive.apk)** · [Release notes](https://github.com/goui12/Morning-Drive/releases)

## Set up your week

1. Save a name and address for each stop, such as Office, Job site, Gas, Groceries, and Home.
2. Open **Friday** and add a trip at **7:00 AM**. Put **Office** first and **Job site** last.
3. Add another Friday trip at **3:00 PM**. Put **Gas**, **Groceries**, and **Home** in that order. Each trip can have up to nine stops, including the destination.
4. Tap **Done** in the Friday editor, then **Save schedule**. Complete the one-time setup to enable automation. Both trips repeat every Friday.

The usual departure time can be shared across days. Each additional trip can have its own time. You can reorder stops, preview a trip in Maps, copy a day to other weekdays, skip the next departure, or pause automation.

**Check for updates** downloads the latest release in your browser. Open the APK and tap **Update**. Version 3 reads schedules from versions 1 and 2. A weekday with one saved destination becomes a trip with one stop at the same departure time.

## Install on Samsung

Open the download on your phone and tap **Install**. If prompted, open **Settings** and enable **Allow from this source** for the browser or file manager that opened the APK. If Samsung's Auto Blocker prevents installation, temporarily turn it off in **Settings → Security and privacy → Auto Blocker**, install the APK, then turn it back on. Do not disable Play Protect.

Inside Morning Drive, the setup buttons guide you through **Alarms & reminders**, **Appear on top**, and **Notifications**. In Samsung's app Battery settings, select **Unrestricted**. Remove Morning Drive from Sleeping or Deep sleeping apps if listed; add it to Never auto sleeping apps if available. Exact menu wording can vary by One UI version.

Open Google Maps once, finish its setup, and allow Maps to use your location. Use **Test navigation** for each saved location to verify that Google Maps recognizes it correctly.

Samsung reference: [Installing apps from a website](https://www.samsung.com/us/support/troubleshoot/TSG10001914/).

## Scheduling behavior

- Scheduled times use the phone’s local time zone. Each departure sends one route to Google Maps, with all stops in the order you saved them.
- If the phone is locked, the trip waits until unlock. Once the next departure time arrives, the newer trip takes priority. For example, an unlock at 3:10 PM opens the 3:00 PM route even if the 7:00 AM trip was missed. Pending trips expire at local midnight.
- **Skip next departure** affects a single occurrence. Skipping Friday morning leaves Friday afternoon and future Fridays scheduled. **Test route in Maps** opens Maps without consuming a scheduled departure.
- **Save schedule** and **Enable** apply to future departures. **Disable** pauses the schedule and retains your stops and weekday plans.
- After a restart, scheduling resumes after the first unlock. Time and time-zone changes reschedule the next departure.

A quiet ongoing notification keeps the unlock listener available while automation is enabled. **Force stop** in Android settings prevents automation until Morning Drive is reopened. Android's foreground-service **Stop** control stops the listener; a later scheduled alarm or app launch can restart it. Use Morning Drive's Disable button to pause deliberately.

The app cannot bypass the lock screen or navigate while the phone is powered off. Samsung battery restrictions or revoked permissions can interrupt automation. Google Maps controls GPS, address resolution, routing, traffic, and guidance. Morning Drive can confirm that it sent the navigation request; it cannot inspect Maps' private navigation state or prove guidance started. Test on your actual phone before relying on a commute.

## Privacy

Saved names, addresses, and schedules stay on the phone. There is no account, analytics, or server. Morning Drive requests no internet or location permission; Google Maps uses its own permissions. Checking for updates opens GitHub in the browser. Signing keys and local settings are excluded from Git.

## Build

Requirements: Bash, JDK 17+, Android SDK platform 36 and build-tools 36.0.0, `zip`, and standard command-line tools. No third-party app libraries are used.

```bash
ANDROID_HOME=/absolute/path/to/android-sdk ./build.sh
```

The signed output is `build/Morning_Drive.apk`. On Goggins, the project is `C:\Users\Cameron\Documents\app_development\Morning Drive`.

The private `signing/` directory on Goggins retains the original key. Another checkout must restore that key securely and supply `SIGNING_KEYSTORE`, `SIGNING_ALIAS`, and `SIGNING_PASSWORD` in the environment or ignored `signing/signing.env`. Never commit the key or password. Windows builds require a suitable Bash environment, such as WSL, with the listed tools.

## Validation

Run the scheduling, migration, storage, and route-encoding checks from the repository root:

```bash
mkdir -p tests/build
javac -d tests/build app/src/main/java/com/cameron/morningdrive/Schedule.java tests/ScheduleTest.java
java -cp tests/build com.cameron.morningdrive.ScheduleTest
bash tests/config-jvm/run-tests.sh
```

The [Android instrumentation tests](tests/android/README.md) use a companion Maps probe on an isolated emulator. Release-specific results for version 2 are archived under `tests/results/` and `docs/releases/v2.0.0.md`.
