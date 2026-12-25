--liquibase formatted sql

--changeset manglora:059-customer-cart-selections
-- Keep the earlier provider-only table for rollback. Those rows identify no
-- customer-selected service, package or variant and cannot become line items.
CREATE TABLE customer_cart_selections (
    user_id UUID NOT NULL REFERENCES app_users(id) ON DELETE CASCADE,
    service VARCHAR(40) NOT NULL,
    profile_id UUID NOT NULL,
    item_group VARCHAR(96) NOT NULL CHECK (TRIM(item_group) <> ''),
    item_id VARCHAR(256) NOT NULL CHECK (TRIM(item_id) <> ''),
    variant_id VARCHAR(256) NOT NULL DEFAULT '',
    added_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (user_id,service,profile_id,item_group,item_id,variant_id)
);
CREATE INDEX ix_cart_selections_profile ON customer_cart_selections(service,profile_id);
--rollback DROP TABLE customer_cart_selections;

--changeset manglora:060-cart-selections-public-listing dbms:postgresql
ALTER TABLE customer_cart_selections ADD CONSTRAINT fk_cart_selections_public_listing
    FOREIGN KEY (service,profile_id) REFERENCES explore_listings(service,id) ON DELETE CASCADE;
--rollback ALTER TABLE customer_cart_selections DROP CONSTRAINT fk_cart_selections_public_listing;
