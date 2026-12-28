--liquibase formatted sql

--changeset manglora:077-client-photos
-- A new attempt replaces the previous challenge for that device. Revoking the
-- session also removes the challenge, while the user's chosen photo survives.
ALTER TABLE device_sessions ADD COLUMN photo_challenge UUID;
ALTER TABLE device_sessions ADD COLUMN photo_challenge_expires_at TIMESTAMP WITH TIME ZONE;

CREATE TABLE client_photos (
    user_id UUID PRIMARY KEY REFERENCES app_users(id) ON DELETE CASCADE,
    photo BYTEA NOT NULL,
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP
);
--rollback DROP TABLE client_photos;
--rollback ALTER TABLE device_sessions DROP COLUMN photo_challenge_expires_at;
--rollback ALTER TABLE device_sessions DROP COLUMN photo_challenge;
