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
