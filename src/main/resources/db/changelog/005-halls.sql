--liquibase formatted sql

--changeset manglora:008-hall-profiles
CREATE TABLE hall_profiles (
    id UUID PRIMARY KEY,
    version BIGINT NOT NULL,
    demo BOOLEAN NOT NULL DEFAULT FALSE,
    profile_data TEXT NOT NULL
);
