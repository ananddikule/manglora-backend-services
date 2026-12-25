--liquibase formatted sql

--changeset manglora:048-provider-portal
CREATE TABLE provider_links (
 id UUID PRIMARY KEY,
 service VARCHAR(40) NOT NULL,
 profile_id UUID NOT NULL,
 user_id UUID REFERENCES app_users(id) ON DELETE SET NULL,
 UNIQUE(service, profile_id)
);
CREATE INDEX ix_provider_account ON provider_links(user_id);
CREATE TABLE provider_blocks (
 link_id UUID NOT NULL REFERENCES provider_links(id) ON DELETE CASCADE,
 blocked_day DATE NOT NULL,
 PRIMARY KEY(link_id,blocked_day)
);
ALTER TABLE dashboard_bookings ADD COLUMN link_id UUID REFERENCES provider_links(id);
CREATE INDEX ix_provider_agenda ON dashboard_bookings(link_id,event_day);
