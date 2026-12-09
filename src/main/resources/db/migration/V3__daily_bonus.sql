ALTER TABLE players
    ADD COLUMN daily_bonus_available BOOLEAN NOT NULL DEFAULT FALSE,
    ADD COLUMN daily_bonus_available_at TIMESTAMPTZ NOT NULL DEFAULT (now() + INTERVAL '24 hours');
