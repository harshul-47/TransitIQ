CREATE TABLE IF NOT EXISTS accounts(id bigserial PRIMARY KEY, name text NOT NULL, email text UNIQUE NOT NULL, password text NOT NULL, role text NOT NULL CHECK(role IN ('PASSENGER','DRIVER','ADMIN')));
CREATE TABLE IF NOT EXISTS buses(id bigserial PRIMARY KEY, label text UNIQUE NOT NULL, route text NOT NULL, driver_id bigint REFERENCES accounts(id), stop_lat double precision NOT NULL, stop_lon double precision NOT NULL);
CREATE TABLE IF NOT EXISTS gps(id bigserial PRIMARY KEY,bus_id bigint REFERENCES buses(id), lat double precision NOT NULL, lon double precision NOT NULL, speed double precision NOT NULL, recorded_at timestamptz DEFAULT now());
CREATE INDEX IF NOT EXISTS gps_bus_time ON gps(bus_id,recorded_at DESC);
ALTER TABLE accounts ADD COLUMN IF NOT EXISTS approval text NOT NULL DEFAULT 'PENDING';
ALTER TABLE accounts ADD COLUMN IF NOT EXISTS phone text;
ALTER TABLE accounts ADD COLUMN IF NOT EXISTS licence text;
ALTER TABLE buses ADD COLUMN IF NOT EXISTS bus_number integer UNIQUE CHECK(bus_number > 0);
CREATE UNIQUE INDEX IF NOT EXISTS accounts_email_normalized ON accounts(lower(trim(email)));
CREATE TABLE IF NOT EXISTS trips(id bigserial PRIMARY KEY, driver_id bigint NOT NULL REFERENCES accounts(id), bus_id bigint NOT NULL REFERENCES buses(id), direction text NOT NULL CHECK(direction IN ('morning','evening')), started_at timestamptz NOT NULL DEFAULT now(), ended_at timestamptz);
CREATE UNIQUE INDEX IF NOT EXISTS active_driver ON trips(driver_id) WHERE ended_at IS NULL;
CREATE UNIQUE INDEX IF NOT EXISTS active_bus ON trips(bus_id) WHERE ended_at IS NULL;
ALTER TABLE gps ADD COLUMN IF NOT EXISTS trip_id bigint REFERENCES trips(id);

CREATE INDEX IF NOT EXISTS gps_trip_time ON gps(trip_id,recorded_at DESC,id DESC);

-- A profile is explicitly supplied and verified by the administrator, per direction.
CREATE TABLE IF NOT EXISTS route_profiles(
  route text NOT NULL,
  direction text NOT NULL CHECK(direction IN ('morning','evening')),
  payload text NOT NULL,
  updated_at timestamptz NOT NULL DEFAULT now(),
  PRIMARY KEY(route,direction)
);
ALTER TABLE buses ADD COLUMN IF NOT EXISTS registration text;
ALTER TABLE buses ADD COLUMN IF NOT EXISTS capacity integer CHECK(capacity IS NULL OR capacity > 0);
ALTER TABLE buses ADD COLUMN IF NOT EXISTS operational boolean NOT NULL DEFAULT true;
CREATE TABLE IF NOT EXISTS approval_audit(
    id bigserial PRIMARY KEY,
    driver_id bigint NOT NULL REFERENCES accounts(id),
    admin_id bigint NOT NULL REFERENCES accounts(id),
    decision text NOT NULL,
    decided_at timestamptz NOT NULL DEFAULT now()
);

CREATE TABLE IF NOT EXISTS favorites (
    account_id bigint NOT NULL REFERENCES accounts(id) ON DELETE CASCADE,
    bus_id bigint NOT NULL REFERENCES buses(id) ON DELETE CASCADE,
    PRIMARY KEY(account_id,bus_id)
);

-- Legacy v5 destination fields are not used for route matching. Do not store fake GPS.
ALTER TABLE buses ALTER COLUMN stop_lat DROP NOT NULL;
ALTER TABLE buses ALTER COLUMN stop_lon DROP NOT NULL;
