--liquibase formatted sql

--changeset manglora:063-explore-portfolio dbms:postgresql splitStatements:false
-- Keep 061's private-album, hidden-record and duplicate-reference filters in one place.
-- Pass ordered image candidates through those checks before storing one public cover.
ALTER FUNCTION explore_card_extras(text,boolean,jsonb) RENAME TO explore_card_extras_061;

CREATE FUNCTION explore_card_extras(kind text, is_demo boolean, data jsonb)
RETURNS jsonb LANGUAGE plpgsql IMMUTABLE AS $card$
DECLARE
    f jsonb := data->'fields';
    a jsonb := coalesce(data->'albums','{}'::jsonb);
    portfolio jsonb;
    candidates jsonb;
    allowed jsonb;
    clips text[];
    group_key text;
BEGIN
    -- Treat an explicit rejection like any other publication switch, including
    -- when the same photo is also listed in a public gallery.
    f := f || coalesce((SELECT jsonb_object_agg(regexp_replace(key,'/Approved$','/Private'),'true')
        FROM jsonb_each_text(f) WHERE key LIKE '%/Approved' AND lower(value)='false'),'{}'::jsonb);
    portfolio := (CASE WHEN jsonb_typeof(data->'images')='array' THEN data->'images' ELSE '[]'::jsonb END)
        || coalesce(a->'Portfolio','[]'::jsonb);
    -- Keep portfolio ownership visible to the duplicate-reference check in 061.
    a := a || jsonb_build_object('Portfolio',portfolio);
    IF EXISTS (SELECT 1 FROM jsonb_each_text(f)
               WHERE key IN ('Portfolio/Hidden','Portfolio/Private') AND lower(value)='true'
                  OR key IN ('Portfolio/Active','Portfolio/Visible','Portfolio/Published',
                              'Portfolio/Show to customers','Portfolio/Customer visibility') AND lower(value)='false')
    THEN portfolio := '[]'::jsonb; END IF;

    clips := ARRAY(
        SELECT jsonb_array_elements_text(value) FROM jsonb_each(a)
        WHERE key LIKE 'Video/%' OR key IN ('Videos','Live performances','Introduction video')
        UNION ALL
        SELECT trim(regexp_split_to_table(value,E'[\\r\\n]+')) FROM jsonb_each_text(f)
        WHERE key ~* '(^|/)(video|videos|featured video|youtube|links|reels|virtual tour)$'
    );
    FOREACH group_key IN ARRAY ARRAY['Cover image','Business logo','Profile photo'] LOOP
        candidates := coalesce(a->group_key,'[]'::jsonb);
        IF group_key='Cover image' THEN candidates := candidates || portfolio; END IF;
        IF jsonb_array_length(candidates)=0 THEN CONTINUE; END IF;
        SELECT coalesce(jsonb_agg(ref ORDER BY pos),'[]'::jsonb) INTO allowed
        FROM jsonb_array_elements_text(candidates) WITH ORDINALITY AS entries(ref,pos)
        WHERE NOT ref=ANY(clips)
          AND ref !~* '^https://([a-z0-9_-]+\.)*(youtube\.com|youtu\.be|vimeo\.com)([/:?#]|$)'
          AND ref !~* '\.(mp4|m4v|avi|mov|mkv|webm|mpeg|mpg|m3u8|3gp|wmv)([?#]|$)'
          AND ref !~* '^https://([a-z0-9_-]+\.)*(wa\.me|whatsapp\.com)/|[?&](phone|mobile|whatsapp)=';
        a := jsonb_set(a,ARRAY[group_key],allowed);
    END LOOP;
    RETURN explore_card_extras_061(kind,is_demo,data || jsonb_build_object('fields',f,'albums',a));
END;
$card$;

-- Rebuild existing cards, including older rows missing media metadata. The
-- original upsert only invalidates city caches for listings that actually change.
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
        EXECUTE format('LOCK TABLE %I IN SHARE ROW EXCLUSIVE MODE',source.table_name);
        EXECUTE format('SELECT refresh_explore_listing(%L,id,demo,profile_data::jsonb) FROM %I',
            source.kind,source.table_name);
    END LOOP;
END;
$backfill$;
