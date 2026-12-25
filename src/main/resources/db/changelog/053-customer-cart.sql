--liquibase formatted sql

--changeset manglora:056-customer-cart
CREATE TABLE customer_cart_items (
    user_id UUID NOT NULL REFERENCES app_users(id) ON DELETE CASCADE,
    service TEXT NOT NULL,
    profile_id UUID NOT NULL,
    added_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (user_id, service, profile_id)
);
CREATE INDEX ix_cart_profile ON customer_cart_items(service, profile_id);
--rollback DROP TABLE customer_cart_items;

--changeset manglora:057-cart-public-listing dbms:postgresql
-- The projection is updated in place on edits, and removed on deletion or deactivation.
ALTER TABLE customer_cart_items ADD CONSTRAINT fk_cart_public_listing
    FOREIGN KEY (service, profile_id) REFERENCES explore_listings(service, id) ON DELETE CASCADE;
--rollback ALTER TABLE customer_cart_items DROP CONSTRAINT fk_cart_public_listing;
