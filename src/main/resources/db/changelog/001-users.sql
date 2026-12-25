--liquibase formatted sql

--changeset manglora:001-users
CREATE TABLE app_users (
    id UUID PRIMARY KEY,
    full_name VARCHAR(160) NOT NULL,
    username VARCHAR(64) NOT NULL UNIQUE,
    email VARCHAR(254) NOT NULL UNIQUE,
    mobile VARCHAR(16) NOT NULL UNIQUE,
    password_hash VARCHAR(255) NOT NULL,
    role VARCHAR(24) NOT NULL,
    active BOOLEAN NOT NULL DEFAULT TRUE,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT ck_user_role CHECK (role IN ('SUPER_ADMIN','ADMIN','EVENT_MANAGER','APP_USER')),
    CONSTRAINT ck_username CHECK (username = LOWER(TRIM(username)) AND username <> '' AND username NOT LIKE '%@%'),
    CONSTRAINT ck_email CHECK (email = LOWER(TRIM(email)) AND email LIKE '%@%')
);

--changeset manglora:002-single-owner dbms:postgresql
CREATE UNIQUE INDEX ux_single_super_admin ON app_users (role) WHERE role = 'SUPER_ADMIN';

--changeset manglora:002-single-owner-test dbms:h2
ALTER TABLE app_users ADD COLUMN owner_slot INT GENERATED ALWAYS AS (CASE WHEN role = 'SUPER_ADMIN' THEN 1 ELSE NULL END) UNIQUE;

--changeset manglora:003-initial-owner
INSERT INTO app_users (id, full_name, username, email, mobile, role, password_hash)
VALUES ('19c67888-0656-495f-a13c-8c21e9d42d53', 'Anand Dikule', 'ananddikule',
        'ananddikule@gmail.com', '9118441844', 'SUPER_ADMIN', '$2a$12$Te65Omwb7DuXeGb4z2jTj.X9apGUm.Qc2VO5CR8RrcyFHXdY4ntbi');
