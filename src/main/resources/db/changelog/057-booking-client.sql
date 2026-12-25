--liquibase formatted sql

--changeset manglora:062-booking-client
-- A legacy contact label is not proof of ownership. Only explicit account links grant access.
ALTER TABLE dashboard_bookings ADD COLUMN client_id UUID REFERENCES app_users(id) ON DELETE SET NULL;
CREATE INDEX ix_booking_client_provider_status ON dashboard_bookings(client_id,link_id,status);
