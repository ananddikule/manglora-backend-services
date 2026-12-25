--liquibase formatted sql

--changeset manglora:005-device-sessions
CREATE TABLE device_sessions (
    id UUID PRIMARY KEY,
    user_id UUID NOT NULL REFERENCES app_users(id) ON DELETE CASCADE,
    auth_version BIGINT NOT NULL,
    device_name VARCHAR(100) NOT NULL,
    current_hash VARCHAR(64) NOT NULL UNIQUE,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL,
    last_used_at TIMESTAMP WITH TIME ZONE NOT NULL,
    expires_at TIMESTAMP WITH TIME ZONE NOT NULL
);
CREATE INDEX ix_device_sessions_user ON device_sessions(user_id, auth_version);
CREATE INDEX ix_device_sessions_expiry ON device_sessions(expires_at);

--changeset manglora:006-used-refresh-tokens
CREATE TABLE consumed_refresh_tokens (
    token_hash VARCHAR(64) PRIMARY KEY,
    session_id UUID NOT NULL REFERENCES device_sessions(id) ON DELETE CASCADE
);
CREATE INDEX ix_consumed_session ON consumed_refresh_tokens(session_id);
