--liquibase formatted sql

--changeset manglora:043-printing-profiles
CREATE TABLE printing_profiles (
    id UUID PRIMARY KEY,
    version BIGINT NOT NULL,
    demo BOOLEAN NOT NULL DEFAULT FALSE,
    profile_data TEXT NOT NULL
);
CREATE TABLE printing_options (
    option_group VARCHAR(160) NOT NULL,
    option_key VARCHAR(256) NOT NULL,
    label VARCHAR(120) NOT NULL,
    sort_order INTEGER NOT NULL DEFAULT 1000,
    PRIMARY KEY(option_group,option_key)
);
CREATE TABLE printing_option_links (
    printing_id UUID NOT NULL REFERENCES printing_profiles(id) ON DELETE CASCADE,
    option_group VARCHAR(160) NOT NULL,
    option_key VARCHAR(256) NOT NULL,
    PRIMARY KEY(printing_id,option_group,option_key),
    FOREIGN KEY(option_group,option_key) REFERENCES printing_options(option_group,option_key)
);
INSERT INTO printing_options(option_group,option_key,label,sort_order) VALUES
('Services','invitation cards','Invitation Cards',0),
('Services','digital invitations','Digital Invitations',1),
('Services','flex printing','Flex Printing',2),
('Services','function posters','Function Posters',3),
('Services','welcome boards','Welcome Boards',4),
('Services','banners','Banners',5),
('Services','standee','Standee',6),
('Services','photo printing','Photo Printing',7),
('Services','menu cards','Menu Cards',8),
('Services','stickers','Stickers',9),
('Services','custom printing','Custom Printing',10),
('Facilities','designing available','Designing available',0),
('Facilities','custom design supported','Custom design supported',1),
('Facilities','home delivery available','Home delivery available',2),
('Facilities','urgent printing available','Urgent printing available',3),
('Facilities','multilingual printing available','Multilingual printing available',4),
('Unit','per card','Per card',0),
('Unit','per design','Per design',1),
('Unit','per sq. ft.','Per sq. ft.',2),
('Unit','per piece','Per piece',3),
('Unit','per sheet','Per sheet',4),
('Unit','per set','Per set',5),
('Unit','per pack','Per pack',6),
('Weekly holiday','no weekly holiday','No weekly holiday',0),
('Weekly holiday','monday','Monday',1),
('Weekly holiday','tuesday','Tuesday',2),
('Weekly holiday','wednesday','Wednesday',3),
('Weekly holiday','thursday','Thursday',4),
('Weekly holiday','friday','Friday',5),
('Weekly holiday','saturday','Saturday',6),
('Weekly holiday','sunday','Sunday',7);
