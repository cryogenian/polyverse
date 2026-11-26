ALTER TABLE worlds
    ADD COLUMN owner_id uuid UNIQUE,
    ADD COLUMN completed_tick bigint NOT NULL DEFAULT 0 CHECK (completed_tick >= 0),
    ADD COLUMN grain bigint NOT NULL DEFAULT 0 CHECK (grain >= 0),
    ADD COLUMN tick_interval_ms integer CHECK (tick_interval_ms > 0),
    ADD COLUMN next_tick_at timestamptz,
    ADD CHECK ((tick_interval_ms IS NULL) = (next_tick_at IS NULL));

CREATE INDEX worlds_next_tick_idx ON worlds (next_tick_at, id);

CREATE TABLE farms (
    id uuid PRIMARY KEY,
    world_id uuid NOT NULL REFERENCES worlds (id),
    grain_per_tick integer NOT NULL CHECK (grain_per_tick > 0)
);

CREATE INDEX farms_world_id_idx ON farms (world_id);

CREATE TABLE tick_jobs (
    id uuid PRIMARY KEY,
    world_id uuid NOT NULL REFERENCES worlds (id),
    tick_number bigint NOT NULL CHECK (tick_number > 0),
    farm_rates integer[] NOT NULL,
    lease_token uuid NOT NULL,
    lease_expires_at timestamptz NOT NULL,
    grain_produced bigint CHECK (grain_produced >= 0),
    UNIQUE (world_id, tick_number)
);
