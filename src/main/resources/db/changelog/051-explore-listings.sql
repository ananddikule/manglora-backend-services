--liquibase formatted sql

--changeset manglora:054-explore-listings dbms:postgresql splitStatements:false
-- Keep the small public card data current in the same transaction as its source profile.
CREATE TABLE explore_listings (
    service text NOT NULL,
    id uuid NOT NULL,
    demo boolean NOT NULL,
    city_key text NOT NULL,
    profile_data text NOT NULL,
    PRIMARY KEY (service, id)
);

CREATE TABLE explore_city_versions (
    city_key text PRIMARY KEY,
    revision bigint NOT NULL
);

-- One projection for both the initial load and later writes. Only copy allowlisted fields.
CREATE FUNCTION refresh_explore_listing(kind text, profile_id uuid, is_demo boolean, data jsonb)
RETURNS void LANGUAGE plpgsql AS $projection$
DECLARE
    f jsonb := data->'fields';
    city text := lower(trim(regexp_replace(f->>'City / village','[[:space:]]+',' ','g')));
    anchor boolean := kind = 'EVENT_ANCHORS';
    display_name text := CASE WHEN anchor THEN f->>'Stage name' ELSE f->>'Business name' END;
    location_key text := CASE WHEN anchor THEN 'Public service point' ELSE 'Address' END;
    visible_pin boolean := NOT anchor OR (f->>'Public service point') ~ '[^[:space:]]';
    fields jsonb;
    offerings jsonb;
BEGIN
    IF coalesce(display_name,'') !~ '[^[:space:]]' THEN
        display_name := CASE WHEN anchor THEN f->>'Anchor name' ELSE f->>'Venue name' END;
    END IF;
    IF coalesce(city,'') = '' OR coalesce(display_name,'') !~ '[^[:space:]]'
            OR lower(coalesce(f->>'Active','true')) <> 'true' THEN
        DELETE FROM explore_listings WHERE service = kind AND id = profile_id;
        RETURN;
    END IF;

    fields := jsonb_strip_nulls(jsonb_build_object(
        CASE WHEN anchor THEN 'Stage name' ELSE 'Business name' END, display_name,
        'City / village', f->>'City / village',
        'State', f->>'State',
        'Verified', f->>'Verified',
        location_key, f->>location_key,
        'Latitude', CASE WHEN visible_pin THEN f->>'Latitude' END,
        'Longitude', CASE WHEN visible_pin THEN f->>'Longitude' END,
        'Google Maps location', CASE WHEN NOT anchor AND trim(coalesce(f->>'Latitude','')) = ''
            AND trim(coalesce(f->>'Longitude','')) = '' THEN f->>'Google Maps location' END
    ));
    SELECT coalesce(jsonb_agg(item ORDER BY pos),'[]'::jsonb) INTO offerings
    FROM (
        SELECT item, pos FROM jsonb_array_elements_text(
            CASE WHEN jsonb_typeof(data->'services') = 'array' THEN data->'services' ELSE '[]'::jsonb END
        ) WITH ORDINALITY AS tags(item,pos)
        WHERE item ~ '[^[:space:]]' ORDER BY pos LIMIT 12
    ) selected_tags;

    INSERT INTO explore_listings AS current_card (service,id,demo,city_key,profile_data)
    VALUES (kind,profile_id,is_demo,city,jsonb_build_object('fields',fields,'services',offerings)::text)
    ON CONFLICT (service,id) DO UPDATE
    SET demo = excluded.demo, city_key = excluded.city_key, profile_data = excluded.profile_data
    WHERE (current_card.demo,current_card.city_key,current_card.profile_data)
       IS DISTINCT FROM (excluded.demo,excluded.city_key,excluded.profile_data);
END;
$projection$;

CREATE FUNCTION sync_explore_profile() RETURNS trigger LANGUAGE plpgsql AS $sync$
BEGIN
    IF TG_OP = 'TRUNCATE' THEN
        DELETE FROM explore_listings WHERE service = TG_ARGV[0];
    ELSE
        IF TG_OP = 'DELETE' OR (TG_OP = 'UPDATE' AND OLD.id <> NEW.id) THEN
            DELETE FROM explore_listings WHERE service = TG_ARGV[0] AND id = OLD.id;
        END IF;
        IF TG_OP <> 'DELETE' THEN
            PERFORM refresh_explore_listing(TG_ARGV[0], NEW.id, NEW.demo, NEW.profile_data::jsonb);
        END IF;
    END IF;
    RETURN NULL;
END;
$sync$;

-- CREATE TRIGGER locks each source against concurrent writes until the backfill commits.
DO $backfill$
DECLARE
    source record;
BEGIN
    FOR source IN SELECT * FROM (VALUES
        ('HALL','hall_profiles'), ('PHOTOGRAPHER','photographer_profiles'),
        ('MEHENDI','mehendi_profiles'), ('DECORATORS','decorator_profiles'),
        ('CATERERS','caterer_profiles'), ('MAKEUP_ARTIST','makeup_profiles'),
        ('BRIDAL_SERVICES','bride_groom_profiles'), ('DJ','dj_sound_profiles'),
        ('FLORISTS','florist_profiles'), ('TENT','tent_profiles'),
        ('FURNITURE','furniture_profiles'), ('TRANSPORTATION','transport_profiles'),
        ('ACCOMMODATION','accommodation_profiles'), ('CAKES','cake_profiles'),
        ('DESSERTS','dessert_profiles'), ('EVENT_ANCHORS','anchor_profiles'),
        ('PRINTING_SERVICES','printing_profiles'), ('FIRECRACKER_SERVICES','firecracker_profiles')
    ) AS sources(kind,table_name)
    LOOP
        EXECUTE format('CREATE TRIGGER sync_explore_row AFTER INSERT OR UPDATE OR DELETE ON %I
            FOR EACH ROW EXECUTE FUNCTION sync_explore_profile(%L)', source.table_name, source.kind);
        EXECUTE format('CREATE TRIGGER sync_explore_truncate AFTER TRUNCATE ON %I
            FOR EACH STATEMENT EXECUTE FUNCTION sync_explore_profile(%L)', source.table_name, source.kind);
        EXECUTE format('SELECT refresh_explore_listing(%L,id,demo,profile_data::jsonb) FROM %I',
            source.kind, source.table_name);
    END LOOP;
END;
$backfill$;

CREATE INDEX ix_explore_listings_city ON explore_listings (city_key);
INSERT INTO explore_city_versions(city_key,revision)
SELECT DISTINCT city_key,1 FROM explore_listings;

-- Retain versions for empty cities. Lock both keys in a consistent order on moves.
CREATE FUNCTION bump_explore_revision() RETURNS trigger LANGUAGE plpgsql AS $revision$
BEGIN
    INSERT INTO explore_city_versions AS versions (city_key,revision)
    SELECT DISTINCT city,1 FROM (VALUES (OLD.city_key),(NEW.city_key)) AS changed(city)
    WHERE city IS NOT NULL ORDER BY city
    ON CONFLICT (city_key) DO UPDATE SET revision = versions.revision + 1;
    RETURN NULL;
END;
$revision$;

CREATE TRIGGER explore_card_changed AFTER INSERT OR UPDATE OR DELETE ON explore_listings
FOR EACH ROW EXECUTE FUNCTION bump_explore_revision();
