--liquibase formatted sql

--changeset manglora:047-dashboard-bookings
CREATE TABLE dashboard_bookings (
 id UUID PRIMARY KEY,
 client VARCHAR(160) NOT NULL,
 event_name VARCHAR(160) NOT NULL,
 service VARCHAR(40) NOT NULL,
 event_day DATE NOT NULL,
 status VARCHAR(16) NOT NULL CHECK (status IN ('PENDING','CONFIRMED','COMPLETED','CANCELLED','DECLINED')),
 created_at TIMESTAMP WITH TIME ZONE DEFAULT CURRENT_TIMESTAMP NOT NULL
);
CREATE INDEX ix_booking_day ON dashboard_bookings(event_day,id);
CREATE INDEX ix_booking_status ON dashboard_bookings(status,event_day,id);
CREATE INDEX ix_booking_service ON dashboard_bookings(service,event_day,id);
