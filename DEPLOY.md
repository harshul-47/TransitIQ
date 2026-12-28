# Deploy BuzzOnTheWay at zero initial hosting cost

BuzzOnTheWay is the public name of the existing TransitIQ application. Keep existing service names, database identifiers and credentials unchanged when upgrading.

## 1. GitHub — keep folder structure intact

Use the **TransitIQ-Web** folder (where pom.xml and Dockerfile are siblings). The repository root must contain:

```
Dockerfile
pom.xml
render.yaml
src/
  main/java/com/transitiq/
  main/resources/static/
  test/java/com/transitiq/
.github/workflows/backend-test.yml
```

Do not drag individual nested files into GitHub's single-level uploader. Use Git or GitHub Desktop to commit the complete folder tree. Keep your old code on a backup branch. Never commit passwords, .env files, database dumps or IDE secrets.

## 2. Database

In your existing Neon TransitIQ project, select the database and branch intended for the application. Copy the connection details in Neon Console (Connect > Java/JDBC or connection string). Do not paste a password into chat. If any password was exposed, rotate it in the provider dashboard first or create a dedicated app role/credential. This app initializes its own tables in the default schema; use a dedicated database/branch for new data and back up existing data.

For Neon host `ep-example.ap-southeast-1.aws.neon.tech`, database name `neondb`, construct the JDBC URL using Java's trusted CA store:

```text
jdbc:postgresql://ep-example.ap-southeast-1.aws.neon.tech:5432/neondb?sslmode=verify-full&sslfactory=org.postgresql.ssl.DefaultJavaSSLFactory
```

Use the exact host, database, and role shown by Neon. URL does not include username or password; add those separately in Render. Use a direct host because the application also applies schema initialization on startup, with a small Hikari pool (maximum five connections).

## 3. Render

Use **New > Web Service**, connect GitHub, select the correct repo and branch.
- Instance type: **Free**
- Runtime: **Docker**
- Dockerfile path: `./Dockerfile` (not a ZIP or flattened repo)
- Root directory: leave blank if Dockerfile/pom.xml/src are at repo root
- Health check: `/api/health`

Set these environment variables (secret values only in Render):
| Key | Value |
| --- | --- |
| SPRING_PROFILES_ACTIVE | cloud |
| DB_URL | JDBC URL from step 2 |
| DB_USER | Neon role |
| DB_PASSWORD | Neon password |
| ADMIN_PASSWORD | choose a strong unique 12+ character password |

Render supplies PORT. Dockerfile compiles and runs Java 17. Do not add an ML service or paid maps. Alternatively create a Blueprint from render.yaml; it uses one free web service with the same five variables.

## 4. Confirm

Monitor build and startup logs. Verify the returned HTTPS URL, then its /api/health endpoint. Log in at the same HTTPS URL from your computer and driver phone. Allow site location permission on the phone. Do not use HTTP on a LAN IP for GPS.

Admin sign-in: admin@transitiq.local / your ADMIN_PASSWORD. Passenger and driver registrations start empty unless importing existing data.

A free Render instance may sleep after inactivity and take about a minute to wake; Neon also has compute/storage/transfer quotas. Do not enable paid resources or keep-alive abuse. See https://render.com/docs/free and https://neon.com/docs/introduction/plans.

## 5. Prepare for real journey use

Register buses, approve drivers, fill verified coordinates for each route direction using the Route geometry screen, review the saved OSRM route for appropriate roads, and conduct a real GPS test. Route names alone cannot produce a valid remaining road distance or ETA.
