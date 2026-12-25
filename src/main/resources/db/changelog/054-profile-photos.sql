--liquibase formatted sql

--changeset manglora:058-profile-photos
-- Photos are loaded separately from the small directory and profile responses.
CREATE TABLE profile_photos (
    id UUID PRIMARY KEY,
    service VARCHAR(40) NOT NULL,
    profile_id UUID NOT NULL,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    photo BYTEA NOT NULL
);
CREATE INDEX ix_profile_photos_owner ON profile_photos(service,profile_id);
--rollback DROP TABLE profile_photos;
