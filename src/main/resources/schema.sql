CREATE TABLE IF NOT EXISTS resources (
    id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    name varchar(100) NOT NULL UNIQUE,
    kind varchar(16) NOT NULL CHECK (kind IN ('ROOM','EQUIPMENT'))
);

CREATE TABLE IF NOT EXISTS reservations (
    id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    resource_id bigint NOT NULL REFERENCES resources(id),
    owner_name varchar(100) NOT NULL,
    starts_at timestamptz NOT NULL,
    ends_at timestamptz NOT NULL,
    cancelled_at timestamptz,
    CHECK (ends_at > starts_at)
);

CREATE INDEX IF NOT EXISTS active_reservations
    ON reservations(resource_id, starts_at, ends_at) WHERE cancelled_at IS NULL;
