--liquibase formatted sql

--changeset manglora:050-registration-otp
CREATE TABLE pending_signup (
 id UUID PRIMARY KEY,
 username VARCHAR(64) NOT NULL,
 full_name VARCHAR(160) NOT NULL,
 email VARCHAR(254) NOT NULL UNIQUE,
 mobile VARCHAR(16) NOT NULL UNIQUE,
 password_hash VARCHAR(255) NOT NULL,
 dev_only BOOLEAN NOT NULL,
 email_required BOOLEAN NOT NULL,
 generation INTEGER NOT NULL,
 attempts INTEGER NOT NULL,
 sent_at BIGINT NOT NULL,
 expires_at BIGINT NOT NULL
);
CREATE INDEX ix_pending_signup_expiry ON pending_signup(expires_at);
CREATE TABLE signup_outbox (
 id UUID PRIMARY KEY,
 signup_id UUID NOT NULL REFERENCES pending_signup(id) ON DELETE CASCADE,
 generation INTEGER NOT NULL,
 channel VARCHAR(12) NOT NULL,
 retry_at BIGINT NOT NULL,
 delivered BOOLEAN NOT NULL DEFAULT FALSE,
 UNIQUE(signup_id,generation,channel)
);
CREATE INDEX ix_signup_retry ON signup_outbox(delivered,retry_at);
CREATE TABLE signup_limits (
 source VARCHAR(64) PRIMARY KEY,
 reset_at BIGINT NOT NULL,
 requests INTEGER NOT NULL
);
