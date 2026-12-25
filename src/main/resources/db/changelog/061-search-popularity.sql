--liquibase formatted sql

--changeset manglora:066-search-popularity
-- Only daily category totals. The key supports a city and date range with or without a state.
CREATE TABLE search_category_daily (
    city_key TEXT NOT NULL,
    search_day DATE NOT NULL,
    state_key TEXT NOT NULL,
    service TEXT NOT NULL,
    searches BIGINT NOT NULL CHECK (searches > 0),
    PRIMARY KEY (city_key, search_day, state_key, service)
);
