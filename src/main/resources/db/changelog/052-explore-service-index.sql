--liquibase formatted sql

--changeset manglora:055-explore-service-index dbms:postgresql
CREATE INDEX ix_explore_listings_city_service ON explore_listings (city_key, service, id);
--rollback DROP INDEX ix_explore_listings_city_service;
