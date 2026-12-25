--liquibase formatted sql

--changeset manglora:065-review-feed dbms:postgresql splitStatements:false
-- The city revision validates both the mixed feed and every category feed.
-- Advance it in the review transaction so cached feeds on all servers see the change.
CREATE FUNCTION bump_explore_review_revision() RETURNS trigger LANGUAGE plpgsql AS $revision$
BEGIN
    IF TG_OP = 'TRUNCATE' THEN
        UPDATE explore_city_versions SET revision = revision + 1;
    ELSIF TG_TABLE_NAME = 'provider_links' THEN
        -- On a cascading delete the review trigger can no longer resolve the old link.
        UPDATE explore_city_versions SET revision = revision + 1
        WHERE city_key IN (
            SELECT c.city_key FROM explore_listings c
            WHERE (c.service,c.id) IN ((OLD.service,OLD.profile_id),(NEW.service,NEW.profile_id))
        );
    ELSE
        UPDATE explore_city_versions SET revision = revision + 1
        WHERE city_key IN (
            SELECT c.city_key
            FROM provider_links p
            JOIN explore_listings c ON c.service=p.service AND c.id=p.profile_id
            WHERE p.id IN (OLD.link_id,NEW.link_id)
            FOR SHARE OF c
        );
    END IF;
    RETURN NULL;
END;
$revision$;

CREATE TRIGGER explore_review_changed AFTER INSERT OR DELETE OR UPDATE OF rating,link_id ON provider_reviews
FOR EACH ROW EXECUTE FUNCTION bump_explore_review_revision();

CREATE TRIGGER explore_review_link_changed AFTER DELETE OR UPDATE OF service,profile_id ON provider_links
FOR EACH ROW EXECUTE FUNCTION bump_explore_review_revision();

CREATE TRIGGER explore_reviews_truncated AFTER TRUNCATE ON provider_reviews
FOR EACH STATEMENT EXECUTE FUNCTION bump_explore_review_revision();
