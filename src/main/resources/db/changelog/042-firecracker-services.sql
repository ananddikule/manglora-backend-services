--liquibase formatted sql

--changeset manglora:045-firecracker-profiles
CREATE TABLE firecracker_profiles (
    id UUID PRIMARY KEY,
    version BIGINT NOT NULL,
    demo BOOLEAN NOT NULL DEFAULT FALSE,
    profile_data TEXT NOT NULL
);
CREATE TABLE firecracker_options (
    option_group VARCHAR(160) NOT NULL,
    option_key VARCHAR(256) NOT NULL,
    label VARCHAR(120) NOT NULL,
    sort_order INTEGER NOT NULL DEFAULT 1000,
    PRIMARY KEY(option_group,option_key)
);
CREATE TABLE firecracker_option_links (
    firecracker_id UUID NOT NULL REFERENCES firecracker_profiles(id) ON DELETE CASCADE,
    option_group VARCHAR(160) NOT NULL,
    option_key VARCHAR(256) NOT NULL,
    PRIMARY KEY(firecracker_id,option_group,option_key),
    FOREIGN KEY(option_group,option_key) REFERENCES firecracker_options(option_group,option_key)
);
INSERT INTO firecracker_options(option_group,option_key,label,sort_order) VALUES
('Events','wedding','Wedding',0),
('Events','reception','Reception',1),
('Events','engagement','Engagement',2),
('Events','baraat','Baraat',3),
('Events','birthday','Birthday',4),
('Events','festival','Festival',5),
('Events','corporate event','Corporate event',6),
('Events','inauguration','Inauguration',7);
