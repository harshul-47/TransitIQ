# BuzzOnTheWay

**Know your bus before it arrives.**

[Live application](https://transitiq-web-cw4d.onrender.com) · Previously TransitIQ. Existing accounts, routes, data and deployment URL are unchanged.

A responsive SRM bus tracking and fleet management academic pilot. Java 17 / Spring Boot 3.5.7 · PostgreSQL · JavaScript / HTML / CSS · secure session-authenticated REST · WebSockets · Leaflet · OpenStreetMap · OSRM. No machine learning, paid API keys or proprietary map SDK.

## What is included

- Passenger account registration/sign-in, live fleet map, trip status, favourites stored in Postgres, route/stop catalogue and arrival notifications while the page is open.
- Driver registration (unique normalized email), mandatory manual approval, available bus selection on every trip, permission-based GPS and start/end controls. GPS sends are rate limited; accuracy above 100 m is discarded by the browser. The browser may pause location updates when backgrounded.
- Admin approval/rejection/suspension, unique positive numerical bus registration, capacity/plate and operational settings, active trip monitoring and force-end, trip history with CSV export, and real GPS analytics.
- Database partial unique indexes prevent two active trips for one driver or one bus, even under concurrent requests. Approval and bus state are locked during trip creation.
- Backend road-distance projection using administrator-verified OSRM road geometry; dynamic stop-wise ETA and estimated arrival clock time in IST from the last minute's average speed (when >=5 km/h); 100 m route deviation and stop geofence; stale GPS after 45 s. No ETA on stale, ambiguous, missing or off-route geometry.
- Authenticated same-origin WebSockets signal data changes; REST supplies authorized data. Polling fallback and stale status refresh run every 12 seconds. Passwords hashed with BCrypt, role checks, CSRF tokens, secure cloud cookies, basic rate limits. No credentials are stored in source.
- The 15 SRM route groups from the provided catalogue have names only; dates and schedules are not displayed. The admin must verify actual stop coordinates for each direction. OSRM car geometry must be checked for bus road restrictions. No invented coordinates or fake live buses.

## Local (Windows / IntelliJ)

1. Extract the project. Open the **TransitIQ-Web** directory containing pom.xml in IntelliJ and import the Maven project.
2. Use a Java 17 or 21 SDK. Ensure PostgreSQL is running and create database `transitiq`. Back up any existing database first.
3. Set environment variables in your IntelliJ run configuration (or PowerShell), using your actual database credentials and a unique admin password of at least 12 characters:

   ```powershell
   $env:DB_URL="jdbc:postgresql://localhost:5432/transitiq"
   $env:DB_USER="postgres"
   $env:DB_PASSWORD="<your local database password>"
   $env:ADMIN_PASSWORD="<choose a strong unique password>"
   ```

4. Run `com.transitiq.App` or `mvn spring-boot:run` from the project root. Schema initializes at startup.
5. Open http://localhost:8080. Sign in as `admin@transitiq.local` using ADMIN_PASSWORD. Passenger and driver accounts are registered in the UI.

## Free cloud (Neon + Render)

See [DEPLOY.md](DEPLOY.md). Docker packages the Java server and static UI together with no Node build step. The Render URL serves browsers independently of your personal computer. Free hosting has cold starts and limits; no 24/7 uptime guarantee.

## Test and demonstration

`mvn test` runs the route-engine tests. With a **disposable** PostgreSQL instance and `RUN_DB_TESTS=true`, `ADMIN_PASSWORD` set, run `mvn test` to also run role, conflict, favourite, WebSocket, GPS and driver-suspension integration tests. Do not use your live database for integration tests. A GitHub Actions workflow creates isolated PostgreSQL automatically.

1. Register a passenger and a driver using separate test emails; verify duplicate registration is rejected.
2. As admin, register Bus 101 and 102; approve the driver. Review route geometry separately.
3. On a phone with location permission, sign into the approved driver account. Start Bus 101; view its live location from another passenger session. Save the bus.
4. Try to start the same bus as a second approved driver; it should fail. End 101, start 102. Suspend an active driver: trip ends and GPS writes are rejected.
5. Confirm route progress after verified coordinates have been supplied. A missing road profile is an expected state, not an error. Do not simulate a real bus in the deployed database.
6. Leave GPS offline 45 seconds and confirm stale status. Use admin history and analytics after ending trips.

## Practical limits

This is an academic pilot, not a safety-critical university transport system. Location on the web is not reliable when the phone is locked, the OS suspends a tab, or network is unavailable; use a native Android foreground service for reliable background tracking. Arrival notifications work while the site is open, not server push to closed devices. Geofence alerts are deduplicated per trip/stop in browser storage. GPS can be spoofed; no transport-dispatch certification. Single Render instance, session state in memory, no multi-node WebSocket broker. No SMS, paid geocoding, real traffic feed or ML. OSRM routes are car-road estimates, not a bus-access guarantee. The public OSM and FOSSGIS services have best-effort availability and usage limits. Keep the pilot small and obtain driver consent and university permission before real fleet use.

## License and providers
Leaflet (vendored 1.6.0, BSD-2-Clause; see vendor/leaflet/LICENSE.txt). Map tiles © OpenStreetMap contributors. FOSSGIS public OSRM endpoint, configurable via OSRM_BASE. See https://operations.osmfoundation.org/policies/tiles/ and https://routing.openstreetmap.de/about.html. No bulk tile downloading, no routing requests for individual GPS samples.
