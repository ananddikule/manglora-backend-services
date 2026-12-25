--liquibase formatted sql

--changeset manglora:053-explore-city-indexes dbms:postgresql
-- Match the city expression used on every branch of the Explore query.
CREATE INDEX ix_hall_explore_city ON hall_profiles ((lower(trim(regexp_replace(cast(profile_data as jsonb)->'fields'->>'City / village','[[:space:]]+',' ','g')))));
CREATE INDEX ix_photographer_explore_city ON photographer_profiles ((lower(trim(regexp_replace(cast(profile_data as jsonb)->'fields'->>'City / village','[[:space:]]+',' ','g')))));
CREATE INDEX ix_mehendi_explore_city ON mehendi_profiles ((lower(trim(regexp_replace(cast(profile_data as jsonb)->'fields'->>'City / village','[[:space:]]+',' ','g')))));
CREATE INDEX ix_decorator_explore_city ON decorator_profiles ((lower(trim(regexp_replace(cast(profile_data as jsonb)->'fields'->>'City / village','[[:space:]]+',' ','g')))));
CREATE INDEX ix_caterer_explore_city ON caterer_profiles ((lower(trim(regexp_replace(cast(profile_data as jsonb)->'fields'->>'City / village','[[:space:]]+',' ','g')))));
CREATE INDEX ix_makeup_explore_city ON makeup_profiles ((lower(trim(regexp_replace(cast(profile_data as jsonb)->'fields'->>'City / village','[[:space:]]+',' ','g')))));
CREATE INDEX ix_bride_groom_explore_city ON bride_groom_profiles ((lower(trim(regexp_replace(cast(profile_data as jsonb)->'fields'->>'City / village','[[:space:]]+',' ','g')))));
CREATE INDEX ix_dj_sound_explore_city ON dj_sound_profiles ((lower(trim(regexp_replace(cast(profile_data as jsonb)->'fields'->>'City / village','[[:space:]]+',' ','g')))));
CREATE INDEX ix_florist_explore_city ON florist_profiles ((lower(trim(regexp_replace(cast(profile_data as jsonb)->'fields'->>'City / village','[[:space:]]+',' ','g')))));
CREATE INDEX ix_tent_explore_city ON tent_profiles ((lower(trim(regexp_replace(cast(profile_data as jsonb)->'fields'->>'City / village','[[:space:]]+',' ','g')))));
CREATE INDEX ix_furniture_explore_city ON furniture_profiles ((lower(trim(regexp_replace(cast(profile_data as jsonb)->'fields'->>'City / village','[[:space:]]+',' ','g')))));
CREATE INDEX ix_transport_explore_city ON transport_profiles ((lower(trim(regexp_replace(cast(profile_data as jsonb)->'fields'->>'City / village','[[:space:]]+',' ','g')))));
CREATE INDEX ix_accommodation_explore_city ON accommodation_profiles ((lower(trim(regexp_replace(cast(profile_data as jsonb)->'fields'->>'City / village','[[:space:]]+',' ','g')))));
CREATE INDEX ix_cake_explore_city ON cake_profiles ((lower(trim(regexp_replace(cast(profile_data as jsonb)->'fields'->>'City / village','[[:space:]]+',' ','g')))));
CREATE INDEX ix_dessert_explore_city ON dessert_profiles ((lower(trim(regexp_replace(cast(profile_data as jsonb)->'fields'->>'City / village','[[:space:]]+',' ','g')))));
CREATE INDEX ix_anchor_explore_city ON anchor_profiles ((lower(trim(regexp_replace(cast(profile_data as jsonb)->'fields'->>'City / village','[[:space:]]+',' ','g')))));
CREATE INDEX ix_printing_explore_city ON printing_profiles ((lower(trim(regexp_replace(cast(profile_data as jsonb)->'fields'->>'City / village','[[:space:]]+',' ','g')))));
CREATE INDEX ix_firecracker_explore_city ON firecracker_profiles ((lower(trim(regexp_replace(cast(profile_data as jsonb)->'fields'->>'City / village','[[:space:]]+',' ','g')))));
