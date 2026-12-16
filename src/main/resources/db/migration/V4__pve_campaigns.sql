CREATE TABLE pve_campaign_progress (
    player_id BIGINT NOT NULL REFERENCES players(id) ON DELETE CASCADE,
    campaign_id TEXT NOT NULL,
    current_stage_id TEXT NOT NULL,
    PRIMARY KEY (player_id, campaign_id)
);

CREATE TABLE pve_campaign_formation (
    player_id BIGINT NOT NULL,
    campaign_id TEXT NOT NULL,
    slot SMALLINT NOT NULL CHECK (slot >= 0),
    template_id TEXT NOT NULL,
    PRIMARY KEY (player_id, campaign_id, slot),
    UNIQUE (player_id, campaign_id, template_id),
    FOREIGN KEY (player_id, campaign_id) REFERENCES pve_campaign_progress(player_id, campaign_id) ON DELETE CASCADE,
    FOREIGN KEY (player_id, template_id) REFERENCES player_cards(player_id, template_id) ON DELETE CASCADE
);

CREATE TABLE pve_campaign_card_hp (
    player_id BIGINT NOT NULL,
    campaign_id TEXT NOT NULL,
    template_id TEXT NOT NULL,
    hp INTEGER NOT NULL CHECK (hp >= 0),
    max_hp INTEGER NOT NULL CHECK (max_hp >= 0 AND hp <= max_hp),
    PRIMARY KEY (player_id, campaign_id, template_id),
    FOREIGN KEY (player_id, campaign_id) REFERENCES pve_campaign_progress(player_id, campaign_id) ON DELETE CASCADE,
    FOREIGN KEY (player_id, template_id) REFERENCES player_cards(player_id, template_id) ON DELETE CASCADE
);

CREATE TABLE pve_stage_progress (
    player_id BIGINT NOT NULL REFERENCES players(id) ON DELETE CASCADE,
    campaign_id TEXT NOT NULL,
    stage_id TEXT NOT NULL,
    victories SMALLINT NOT NULL DEFAULT 0 CHECK (victories BETWEEN 0 AND 5),
    cooldown_until TIMESTAMPTZ,
    locked_after_loss BOOLEAN NOT NULL DEFAULT FALSE,
    PRIMARY KEY (player_id, campaign_id, stage_id),
    FOREIGN KEY (player_id, campaign_id) REFERENCES pve_campaign_progress(player_id, campaign_id) ON DELETE CASCADE
);

CREATE TABLE pve_reward_claims (
    player_id BIGINT NOT NULL REFERENCES players(id) ON DELETE CASCADE,
    reward_key UUID NOT NULL,
    campaign_id TEXT NOT NULL,
    stage_id TEXT NOT NULL,
    claimed_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    PRIMARY KEY (player_id, reward_key),
    FOREIGN KEY (player_id, campaign_id) REFERENCES pve_campaign_progress(player_id, campaign_id) ON DELETE CASCADE
);
