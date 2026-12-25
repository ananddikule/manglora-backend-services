--liquibase formatted sql

--changeset manglora:004-provider-and-login-version
ALTER TABLE app_users DROP CONSTRAINT ck_user_role;
ALTER TABLE app_users ADD CONSTRAINT ck_user_role CHECK (role IN ('SUPER_ADMIN','ADMIN','EVENT_MANAGER','APP_USER','SERVICE_PROVIDER'));
ALTER TABLE app_users ADD COLUMN auth_version BIGINT NOT NULL DEFAULT 0;
