CREATE TABLE dialogue_sessions (
    user_id BIGINT PRIMARY KEY REFERENCES players(id) ON DELETE CASCADE,
    state_key VARCHAR(64) NOT NULL,
    context_json JSONB NOT NULL DEFAULT '{}'::jsonb,
    revision BIGINT NOT NULL DEFAULT 0 CHECK (revision >= 0),
    expires_at TIMESTAMPTZ,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE INDEX dialogue_sessions_expiry_idx ON dialogue_sessions(expires_at) WHERE expires_at IS NOT NULL;
