--liquibase formatted sql

--changeset manglora:011-photographer-profiles
CREATE TABLE photographer_profiles (
    id UUID PRIMARY KEY,
    version BIGINT NOT NULL,
    demo BOOLEAN NOT NULL DEFAULT FALSE,
    profile_data TEXT NOT NULL
);
