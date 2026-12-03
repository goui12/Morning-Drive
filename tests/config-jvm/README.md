# Config migration and persistence tests

Run from the repository root with JDK 17 or newer and curl available:

```sh
bash tests/config-jvm/run-tests.sh
```

The runner compiles the production `Config.java`, `Schedule.java`, and `RouteUri.java`, with minimal host-only `android.content.Context` / `SharedPreferences` facades and an in-memory preference implementation. It downloads pinned `org.json:json:20240303` from Maven Central into the ignored `build` directory and verifies its SHA-256. This JSON implementation is for these JVM tests only; the APK uses Android's built-in JSON implementation and receives no dependency from this test.

The configuration checks cover migration from both older plan formats, independent daily departures, ordered stops, time conflicts, pause and resume, stale edits, per-trip handled and skipped occurrences, failure to save, and recovery from unreadable plans. The route checks exercise Google Maps address encoding, waypoint order, and length limits. Device-level fixtures are in `tests/android/`.
