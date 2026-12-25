--liquibase formatted sql

--changeset manglora:064-provider-reviews
-- Each link identifies one service and profile, independent of the assigned provider login.
CREATE TABLE provider_reviews (
    link_id UUID NOT NULL REFERENCES provider_links(id) ON DELETE CASCADE,
    client_id UUID NOT NULL REFERENCES app_users(id) ON DELETE CASCADE,
    rating INTEGER NOT NULL CHECK (rating BETWEEN 1 AND 5),
    comment VARCHAR(1000) NOT NULL DEFAULT '',
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (link_id, client_id)
);
CREATE INDEX ix_provider_reviews_recent ON provider_reviews(link_id, created_at DESC, client_id);
