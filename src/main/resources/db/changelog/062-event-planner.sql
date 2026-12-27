--liquibase formatted sql

--changeset manglora:067-event-planner
CREATE TABLE planner_questionnaires (
    id VARCHAR(64) PRIMARY KEY,
    definition TEXT NOT NULL,
    version INTEGER NOT NULL DEFAULT 1 CHECK (version > 0)
);

-- Keep the exact event, quantities and estimates together. This is not a reservation.
CREATE TABLE customer_event_plans (
    id UUID PRIMARY KEY,
    user_id UUID NOT NULL REFERENCES app_users(id) ON DELETE CASCADE,
    fingerprint VARCHAR(64) NOT NULL,
    request_data TEXT NOT NULL,
    option_data TEXT NOT NULL,
    saved BOOLEAN NOT NULL,
    in_cart BOOLEAN NOT NULL,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT event_plan_status CHECK (saved OR in_cart),
    UNIQUE (user_id, fingerprint)
);
CREATE INDEX customer_event_plans_owner ON customer_event_plans (user_id, in_cart, created_at);
