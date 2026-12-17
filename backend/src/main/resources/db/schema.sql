CREATE TABLE IF NOT EXISTS tutor_users (
    id BIGSERIAL PRIMARY KEY,
    username VARCHAR(64) NOT NULL UNIQUE,
    password_hash VARCHAR(255) NOT NULL,
    is_guest BOOLEAN NOT NULL DEFAULT FALSE,
    expires_at TIMESTAMP WITH TIME ZONE,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX IF NOT EXISTS idx_tutor_users_guest_expires
    ON tutor_users (is_guest, expires_at);

CREATE TABLE IF NOT EXISTS tutor_profiles (
    user_id BIGINT PRIMARY KEY REFERENCES tutor_users(id) ON DELETE CASCADE,
    initialized BOOLEAN NOT NULL DEFAULT FALSE,
    tiers_json JSONB NOT NULL DEFAULT '{}',
    languages_json JSONB NOT NULL DEFAULT '[]',
    scaffolds_json JSONB NOT NULL DEFAULT '[]',
    unchecked_vocab_json JSONB NOT NULL DEFAULT '[]',
    banned_words_json JSONB NOT NULL DEFAULT '[]',
    boundaries_json JSONB NOT NULL DEFAULT '[]',
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE IF NOT EXISTS tutor_knowledge_points (
    id BIGSERIAL PRIMARY KEY,
    user_id BIGINT NOT NULL REFERENCES tutor_users(id) ON DELETE CASCADE,
    name VARCHAR(128) NOT NULL,
    domains_json JSONB NOT NULL DEFAULT '[]',
    status VARCHAR(32) NOT NULL DEFAULT 'unknown',
    evidence TEXT,
    sticking_point TEXT,
    user_words TEXT,
    ai_note TEXT,
    key_material_json JSONB NOT NULL DEFAULT '[]',
    signals_json JSONB NOT NULL DEFAULT '[]',
    breakpoint TEXT,
    stuck_reason TEXT,
    blocked_by VARCHAR(128),
    box INT NOT NULL DEFAULT 1,
    learned_at DATE,
    next_review_date DATE,
    last_review_result VARCHAR(32),
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX IF NOT EXISTS idx_tutor_kp_user_status
    ON tutor_knowledge_points (user_id, status);

CREATE INDEX IF NOT EXISTS idx_tutor_kp_user_review
    ON tutor_knowledge_points (user_id, next_review_date);

CREATE TABLE IF NOT EXISTS tutor_review_cards (
    id BIGSERIAL PRIMARY KEY,
    user_id BIGINT NOT NULL REFERENCES tutor_users(id) ON DELETE CASCADE,
    primary_point_id BIGINT NOT NULL REFERENCES tutor_knowledge_points(id) ON DELETE CASCADE,
    related_point_ids_json JSONB NOT NULL DEFAULT '[]',
    slug VARCHAR(128) NOT NULL,
    title VARCHAR(255) NOT NULL,
    front TEXT NOT NULL,
    back_json JSONB NOT NULL DEFAULT '{}',
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX IF NOT EXISTS idx_tutor_cards_user
    ON tutor_review_cards (user_id);

CREATE UNIQUE INDEX IF NOT EXISTS uk_tutor_cards_user_primary_point
    ON tutor_review_cards (user_id, primary_point_id);

CREATE TABLE IF NOT EXISTS tutor_study_sessions (
    id BIGSERIAL PRIMARY KEY,
    user_id BIGINT NOT NULL REFERENCES tutor_users(id) ON DELETE CASCADE,
    point_id BIGINT REFERENCES tutor_knowledge_points(id) ON DELETE SET NULL,
    phase VARCHAR(32) NOT NULL DEFAULT 'diagnose',
    question TEXT NOT NULL,
    context_json JSONB NOT NULL DEFAULT '{}',
    status VARCHAR(32) NOT NULL DEFAULT 'active',
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX IF NOT EXISTS idx_tutor_sessions_user
    ON tutor_study_sessions (user_id);

CREATE TABLE IF NOT EXISTS tutor_session_messages (
    id BIGSERIAL PRIMARY KEY,
    session_id BIGINT NOT NULL REFERENCES tutor_study_sessions(id) ON DELETE CASCADE,
    user_id BIGINT NOT NULL REFERENCES tutor_users(id) ON DELETE CASCADE,
    role VARCHAR(32) NOT NULL,
    content TEXT NOT NULL,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX IF NOT EXISTS idx_tutor_messages_session
    ON tutor_session_messages (session_id);

CREATE TABLE IF NOT EXISTS tutor_review_logs (
    id BIGSERIAL PRIMARY KEY,
    user_id BIGINT NOT NULL REFERENCES tutor_users(id) ON DELETE CASCADE,
    point_id BIGINT NOT NULL REFERENCES tutor_knowledge_points(id) ON DELETE CASCADE,
    result VARCHAR(32) NOT NULL,
    via VARCHAR(32) NOT NULL DEFAULT 'card',
    note TEXT,
    reviewed_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    card_id BIGINT,
    box_before INT,
    box_after INT,
    status_before VARCHAR(32),
    status_after VARCHAR(32),
    stage_reached SMALLINT
);

-- 已有 PostgreSQL 实例上 CREATE TABLE IF NOT EXISTS 不会补列；这些语句不含外键，可重复执行。
ALTER TABLE tutor_review_logs ADD COLUMN IF NOT EXISTS card_id BIGINT;
ALTER TABLE tutor_review_logs ADD COLUMN IF NOT EXISTS box_before INT;
ALTER TABLE tutor_review_logs ADD COLUMN IF NOT EXISTS box_after INT;
ALTER TABLE tutor_review_logs ADD COLUMN IF NOT EXISTS status_before VARCHAR(32);
ALTER TABLE tutor_review_logs ADD COLUMN IF NOT EXISTS status_after VARCHAR(32);
ALTER TABLE tutor_review_logs ADD COLUMN IF NOT EXISTS stage_reached SMALLINT;

CREATE INDEX IF NOT EXISTS idx_tutor_review_logs_user
    ON tutor_review_logs (user_id, reviewed_at);

CREATE TABLE IF NOT EXISTS tutor_review_items (
    id BIGSERIAL PRIMARY KEY,
    user_id BIGINT NOT NULL REFERENCES tutor_users(id) ON DELETE CASCADE,
    point_id BIGINT NOT NULL REFERENCES tutor_knowledge_points(id) ON DELETE CASCADE,
    card_id BIGINT NOT NULL REFERENCES tutor_review_cards(id) ON DELETE CASCADE,
    stage SMALLINT NOT NULL DEFAULT 1,
    status VARCHAR(32) NOT NULL DEFAULT 'active',
    result VARCHAR(32),
    walkthrough_text TEXT,
    last_feedback_json JSONB NOT NULL DEFAULT '{}',
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX IF NOT EXISTS idx_tutor_review_items_user_status
    ON tutor_review_items (user_id, status, updated_at);
