-- Aggregator schema. Runs on every start; every statement is idempotent.
--
-- All three tables are keyed by provider. Data from Provider A and data from Provider B never
-- share a row, so a sequence or ball id from one provider is never compared with the other's.

-- The latest applied scoreboard for one provider of one match. Exactly one row per
-- (match, provider); it is replaced only by a strictly newer (sequence, revision).
CREATE TABLE IF NOT EXISTS score_snapshots (
    match_id      TEXT    NOT NULL,
    provider      TEXT    NOT NULL,
    sequence      INTEGER NOT NULL,
    revision      INTEGER NOT NULL CHECK (revision >= 1),
    status        TEXT    NOT NULL CHECK (status IN ('scheduled', 'live', 'innings_break', 'completed', 'abandoned')),
    innings       INTEGER NOT NULL,
    runs          INTEGER NOT NULL,
    wickets       INTEGER NOT NULL,
    overs         TEXT    NOT NULL,
    provider_time TEXT,
    applied_at    TEXT    NOT NULL,
    PRIMARY KEY (match_id, provider)
);

-- One row per logical ball per provider. The primary key is what makes a repeated ball an
-- update of the same row instead of a second copy.
CREATE TABLE IF NOT EXISTS commentary_items (
    match_id      TEXT    NOT NULL,
    provider      TEXT    NOT NULL,
    ball_id       TEXT    NOT NULL,
    sequence      INTEGER NOT NULL,
    revision      INTEGER NOT NULL CHECK (revision >= 1),
    innings       INTEGER NOT NULL,
    over_number   INTEGER NOT NULL,
    ball_number   INTEGER NOT NULL,
    text          TEXT    NOT NULL,
    provider_time TEXT,
    applied_at    TEXT    NOT NULL,
    PRIMARY KEY (match_id, provider, ball_id)
);

-- Serves "commentary of one provider in display order" straight from the index.
CREATE INDEX IF NOT EXISTS idx_commentary_display_order
    ON commentary_items (match_id, provider, sequence, ball_id);

-- Every webhook delivery that was processed. The primary key is the idempotency key: a
-- retried delivery fails to insert here and is skipped.
CREATE TABLE IF NOT EXISTS push_deliveries (
    provider    TEXT NOT NULL,
    delivery_id TEXT NOT NULL,
    match_id    TEXT NOT NULL,
    received_at TEXT NOT NULL,
    PRIMARY KEY (provider, delivery_id)
);
