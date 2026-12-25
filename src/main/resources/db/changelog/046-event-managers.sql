--liquibase formatted sql

--changeset manglora:049-event-managers
ALTER TABLE dashboard_bookings ADD COLUMN manager_id UUID REFERENCES app_users(id) ON DELETE SET NULL;
CREATE INDEX ix_manager_calendar ON dashboard_bookings(manager_id,event_day,id);
