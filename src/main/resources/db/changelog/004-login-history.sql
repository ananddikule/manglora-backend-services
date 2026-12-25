--liquibase formatted sql

--changeset manglora:007-login-history
CREATE TABLE login_history (
    id UUID PRIMARY KEY,
    user_id UUID NOT NULL REFERENCES app_users(id) ON DELETE CASCADE,
    event_type VARCHAR(32) NOT NULL,
    device_name VARCHAR(100) NOT NULL,
    installation UUID,
    new_device BOOLEAN NOT NULL,
    ip_address VARCHAR(64),
    signed_in_at TIMESTAMP WITH TIME ZONE NOT NULL,
    last_seen_at TIMESTAMP WITH TIME ZONE,
    expires_at TIMESTAMP WITH TIME ZONE,
    ended_at TIMESTAMP WITH TIME ZONE,
    end_reason VARCHAR(32),
    reported_at TIMESTAMP WITH TIME ZONE
);
CREATE INDEX ix_login_history_recent ON login_history(user_id,signed_in_at DESC,id DESC);
CREATE INDEX ix_login_history_install ON login_history(user_id,installation);
INSERT INTO login_history(id,user_id,event_type,device_name,new_device,signed_in_at,last_seen_at,expires_at)
SELECT id,user_id,'LOGIN',device_name,FALSE,created_at,last_used_at,expires_at FROM device_sessions;
