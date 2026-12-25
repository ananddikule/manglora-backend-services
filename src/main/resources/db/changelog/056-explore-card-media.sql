--liquibase formatted sql

--changeset manglora:061-explore-card-media dbms:postgresql splitStatements:false
-- Derive public labels and image references at write time. The city query still
-- reads only explore_listings and never joins profiles or photo byte arrays.
CREATE FUNCTION explore_card_extras(kind text, is_demo boolean, data jsonb)
RETURNS jsonb LANGUAGE plpgsql IMMUTABLE AS $card$
DECLARE
    f jsonb := data->'fields';
    a jsonb := coalesce(data->'albums','{}'::jsonb);
    hidden text[];
    hidden_names text[];
    children text[];
    chips text;
    groups text[];
    tags text[] := '{}';
    package_count integer;
    media jsonb := '{}';
    source record;
    label text;
    group_key text;
    ref text;
    resource text;
BEGIN
    -- A publication switch can belong to a record, gallery or named service.
    SELECT ARRAY(
        SELECT regexp_replace(key,'/[^/]+$','') FROM jsonb_each_text(f)
        WHERE (key ~ '/(Hidden|Private)$' AND lower(value)='true')
            OR (key ~ '/(Active|Visible|Show to customers|Customer visibility|Published)$' AND lower(value)='false')
    ) INTO hidden;
    IF kind='HALL' THEN
        hidden := hidden || ARRAY(SELECT jsonb_array_elements_text(a->'Availability'));
    ELSIF kind='FIRECRACKER_SERVICES' THEN
        hidden := hidden || ARRAY(
            SELECT item FROM unnest(ARRAY['Services','Categories','Products']) g
            CROSS JOIN LATERAL jsonb_array_elements_text(a->g) item
            WHERE lower(coalesce(f->>(item||'/Active'),''))<>'true'
                OR g='Products' AND (lower(coalesce(f->>(item||'/Approved'),''))<>'true'
                    OR lower(coalesce(f->>(item||'/Visible'),''))<>'true'
                    OR NOT coalesce((a->'Categories') ? (f->>(item||'/Category')),false)
                    OR lower(coalesce(f->>((f->>(item||'/Category'))||'/Active'),''))<>'true'
                    OR (f->>(item||'/Category'))=ANY(hidden))
        );
    END IF;
    IF cardinality(hidden)>0 THEN
        -- Child records can have independent IDs. An unpublished parent makes
        -- its variants and dependent packages private too.
        LOOP
            SELECT ARRAY(
                SELECT child FROM (
                    SELECT jsonb_array_elements_text(value) child FROM jsonb_each(a)
                    WHERE key ~ '/(Variants|Vehicles|Weights|Slabs|Bulk|Functions|Meals)$'
                           AND regexp_replace(key,'/[^/]+$','')=ANY(hidden)
                       OR left(key,9)='variants/' AND substr(key,10)=ANY(hidden)
                    UNION
                    SELECT split_part(key,'/',1) FROM jsonb_each_text(f)
                    WHERE right(key,7)='/Parent' AND value=ANY(hidden)
                    UNION
                    SELECT pack FROM unnest(ARRAY['Packages','Event packages','Plate packages','Wedding packages']) g
                    CROSS JOIN LATERAL jsonb_array_elements_text(a->g) pack
                    WHERE EXISTS (SELECT 1 FROM jsonb_each(a) x WHERE split_part(x.key,'/',1)=pack AND x.value ?| hidden)
                       OR EXISTS (SELECT 1 FROM jsonb_each_text(f) x WHERE split_part(x.key,'/',1)=pack AND x.value=ANY(hidden))
                ) ids WHERE child IS NOT NULL AND NOT child=ANY(hidden)
            ) INTO children;
            EXIT WHEN cardinality(children)=0;
            hidden := hidden || children;
        END LOOP;
    END IF;
    hidden_names := ARRAY(SELECT f->>(item||'/Name') FROM unnest(hidden) item WHERE f ? (item||'/Name'));

    SELECT count(DISTINCT pack) INTO package_count
    FROM unnest(CASE kind
        WHEN 'FURNITURE' THEN ARRAY['Wedding packages']
        WHEN 'CATERERS' THEN ARRAY['Plate packages','Event packages']
        WHEN 'DECORATORS' THEN ARRAY['Packages','Event packages']
        WHEN 'EVENT_ANCHORS' THEN ARRAY[]::text[]
        WHEN 'PRINTING_SERVICES' THEN ARRAY[]::text[]
        WHEN 'FIRECRACKER_SERVICES' THEN ARRAY[]::text[]
        ELSE ARRAY['Packages']
    END) g CROSS JOIN LATERAL jsonb_array_elements_text(a->g) pack
    WHERE NOT pack=ANY(hidden) AND NOT g=ANY(hidden) AND f->>(pack||'/Name') ~ '[^[:space:]]';

    -- Hiding a camera kit does not withdraw the shoot package.
    IF kind='PHOTOGRAPHER' AND lower(coalesce(f->>'Show kit','false'))<>'true' THEN
        hidden := hidden || ARRAY(SELECT jsonb_array_elements_text(a->'Equipment'));
    END IF;

    -- Match the primary chip lists and public item-name fallbacks in ExploreCard.
    SELECT t.chips,t.groups INTO chips,groups FROM (VALUES
        ('HALL','Venue types',ARRAY['Spaces']),
        ('PHOTOGRAPHER',NULL,ARRAY['Shoot services','Products']),
        ('MEHENDI','Customer',ARRAY['Designs']),
        ('DECORATORS','Event type',ARRAY['Designs']),
        ('CATERERS','Catering type',ARRAY['Plate packages','Live counters']),
        ('MAKEUP_ARTIST','For',ARRAY['Services','Makeup looks']),
        ('BRIDAL_SERVICES','For',ARRAY['Styling services','Products']),
        ('DJ','Services',ARRAY['Sound equipment','Lighting']),
        ('FLORISTS','Types',ARRAY['Loose flowers','Floral products']),
        ('TENT','Types',ARRAY['Tents & mandaps','Rental items']),
        ('FURNITURE','Furniture types',ARRAY['Catalogue']),
        ('TRANSPORTATION','Services',ARRAY['Vehicle models']),
        ('ACCOMMODATION',NULL,ARRAY['Rooms']),
        ('CAKES','Categories',ARRAY['Cake designs']),
        ('DESSERTS',NULL,ARRAY['Counters']),
        ('EVENT_ANCHORS','Events',ARRAY[]::text[]),
        ('PRINTING_SERVICES','Printing services',ARRAY[]::text[]),
        ('FIRECRACKER_SERVICES','Events',ARRAY['Services','Products'])
    ) t(service,chips,groups) WHERE t.service=kind;
    FOR tier IN 1..3 LOOP
        FOR source IN
            SELECT value AS item FROM jsonb_array_elements_text(
                CASE WHEN tier=1 AND jsonb_typeof(data->'services')='array' THEN data->'services'
                     WHEN tier=2 AND NOT chips=ANY(hidden) THEN a->chips END)
            UNION ALL
            SELECT value FROM unnest(groups) g CROSS JOIN LATERAL jsonb_array_elements_text(a->g)
                WHERE tier=3 AND NOT g=ANY(hidden)
        LOOP
            IF source.item=ANY(hidden) THEN CONTINUE; END IF;
            label := trim(CASE WHEN tier=3 THEN f->>(source.item||'/Name') ELSE source.item END);
            IF coalesce(label,'')='' OR length(label)>160 OR label=ANY(tags) OR label=ANY(hidden_names)
                OR label ~* '^(/|[a-z]:[/\\]|(https?|content|file|android\.resource|intent|javascript|blob|data|ftp|photo|demo|mehendi-demo):|[0-9a-f]{8}(-[0-9a-f]{4}){3}-[0-9a-f]{12}$)'
                THEN CONTINUE; END IF;
            resource := CASE kind
                WHEN 'DESSERTS' THEN coalesce(f->>('item/'||label),'dish/'||label)
                WHEN 'EVENT_ANCHORS' THEN 'event/'||label
                WHEN 'PRINTING_SERVICES' THEN 'service/'||label END;
            IF resource=ANY(hidden) THEN CONTINUE; END IF;
            tags := array_append(tags,label);
            EXIT WHEN cardinality(tags)=12;
        END LOOP;
        EXIT WHEN cardinality(tags)>0;
    END LOOP;

    FOREACH group_key IN ARRAY ARRAY['Cover image','Business logo','Profile photo'] LOOP
        IF group_key=ANY(hidden) OR group_key='Profile photo' AND media ? 'Business logo' THEN CONTINUE; END IF;
        FOR ref IN SELECT jsonb_array_elements_text(a->group_key) LOOP
            IF is_demo AND ref IN ('demo:royal','demo:peach','demo:marigold','mehendi-demo:arabic','mehendi-demo:bridal') THEN
                -- Bundled artwork can be reused in multiple albums.
            ELSIF length(ref)<=2048 AND (ref ~ '^photo:[0-9a-fA-F]{8}(-[0-9a-fA-F]{4}){3}-[0-9a-fA-F]{12}$'
                    OR ref ~ '^https://[a-zA-Z0-9.-]+(:[0-9]+)?([/?#][^[:space:]]*)?$') THEN
                -- Never promote a duplicate reference from a document or hidden album.
                IF EXISTS (
                    SELECT 1 FROM jsonb_each(a) x WHERE x.value ? ref AND (
                        x.key ~* 'internal|private|admin|confidential|document|registration|licen[cs]e|insurance|inspection|identity|certificate|permissions|approval status|permission status|gst[ _-]*(number|no|in)|fssai|verification status|owner id|(^|/)(doc|permit|draft|password|secret|token|account number|bank details|id proof|aadhaar|pan number)(/|$)'
                        OR EXISTS (SELECT 1 FROM unnest(hidden) h WHERE strpos('/'||x.key||'/','/'||h||'/')>0)
                    )
                ) THEN CONTINUE; END IF;
            ELSE
                CONTINUE;
            END IF;
            media := media || jsonb_build_object(group_key,jsonb_build_array(ref));
            EXIT;
        END LOOP;
    END LOOP;
    RETURN jsonb_build_object('services',tags,'albums',media,'packageCount',package_count);
END;
$card$;

-- The existing sync_explore_profile triggers call this function for all 18 tables.
CREATE OR REPLACE FUNCTION refresh_explore_listing(kind text, profile_id uuid, is_demo boolean, data jsonb)
RETURNS void LANGUAGE plpgsql AS $projection$
DECLARE
    f jsonb := data->'fields';
    city text := lower(trim(regexp_replace(f->>'City / village','[[:space:]]+',' ','g')));
    anchor boolean := kind = 'EVENT_ANCHORS';
    display_name text := CASE WHEN anchor THEN f->>'Stage name' ELSE f->>'Business name' END;
    location_key text := CASE WHEN anchor THEN 'Public service point' ELSE 'Address' END;
    visible_pin boolean := NOT anchor OR (f->>'Public service point') ~ '[^[:space:]]';
    fields jsonb;
    extras jsonb;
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
        'Gender', CASE WHEN anchor AND is_demo THEN f->>'Gender' END,
        location_key, f->>location_key,
        'Latitude', CASE WHEN visible_pin THEN f->>'Latitude' END,
        'Longitude', CASE WHEN visible_pin THEN f->>'Longitude' END,
        'Google Maps location', CASE WHEN NOT anchor AND trim(coalesce(f->>'Latitude','')) = ''
            AND trim(coalesce(f->>'Longitude','')) = '' THEN f->>'Google Maps location' END
    ));
    extras := explore_card_extras(kind,is_demo,data);
    fields := fields || jsonb_build_object('Package count',extras->>'packageCount');
    INSERT INTO explore_listings AS current_card (service,id,demo,city_key,profile_data)
    VALUES (kind,profile_id,is_demo,city,
        (jsonb_build_object('fields',fields) || (extras-'packageCount'))::text)
    ON CONFLICT (service,id) DO UPDATE
    SET demo = excluded.demo, city_key = excluded.city_key, profile_data = excluded.profile_data
    WHERE (current_card.demo,current_card.city_key,current_card.profile_data)
       IS DISTINCT FROM (excluded.demo,excluded.city_key,excluded.profile_data);
END;
$projection$;

-- Stabilise each source during backfill. The existing card-change trigger bumps
-- city revisions for changed rows, invalidating cached responses across instances.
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
        EXECUTE format('LOCK TABLE %I IN SHARE ROW EXCLUSIVE MODE', source.table_name);
        EXECUTE format('SELECT refresh_explore_listing(%L,id,demo,profile_data::jsonb) FROM %I',
            source.kind, source.table_name);
    END LOOP;
END;
$backfill$;
