package com.janmeterai.service.mangalora_services.serviceimpl;

import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import tools.jackson.databind.ObjectMapper;
import static org.junit.jupiter.api.Assertions.*;

class ExploreCacheTests {
    private static JdbcTemplate compactDb() {
        var db = new JdbcTemplate(new DriverManagerDataSource(
                "jdbc:h2:mem:explore_cache_"+java.util.UUID.randomUUID()+";MODE=PostgreSQL;DB_CLOSE_DELAY=-1"));
        db.execute("CREATE TABLE explore_city_versions(city_key text PRIMARY KEY, revision bigint)");
        db.execute("CREATE TABLE explore_listings(service text, id uuid, demo boolean, city_key text, profile_data text)");
        db.execute("CREATE TABLE provider_links(id uuid PRIMARY KEY,service text,profile_id uuid)");
        db.execute("CREATE TABLE provider_reviews(link_id uuid,client_id uuid,rating integer,comment text)");
        return db;
    }

    @Test void missingRankingTableStillReturnsOnlyAvailableLocalSuggestions() {
        // The compact fixture has public city listings but no search_category_daily table.
        var db=compactDb();
        var json=new ObjectMapper();
        var search=new ProviderSearchService(new ExploreService(db,json,true),json,new SearchPopularity(db));
        db.update("INSERT INTO explore_city_versions VALUES ('omerga',1)");
        for(String service:java.util.List.of("DJ","HALL","HALL")){
            db.update("INSERT INTO explore_listings VALUES (?,random_uuid(),false,'omerga',?)",service,"""
                    {"fields":{"Business name":"Local","City / village":"Omerga","State":"Maharashtra"},"services":[]}
                    """);
        }
        db.update("INSERT INTO explore_listings VALUES ('CAKES',random_uuid(),false,'omerga',?)","""
                {"fields":{"Business name":"Other","City / village":"Omerga","State":"Karnataka"},"services":[]}
                """);
        var top=search.top("Umarga","MH");
        assertFalse(top.popular());
        assertEquals(java.util.List.of("HALL","DJ"),top.categories());
    }

    @Test void unavailablePublicFeedIsNeverTreatedAsEmptySearchRankings() {
        var db=compactDb();
        var json=new ObjectMapper();
        var search=new ProviderSearchService(new ExploreService(db,json,true),json,new SearchPopularity(db));
        db.execute("DROP TABLE explore_city_versions");
        assertThrows(DataAccessException.class,()->search.top("Omerga","MH"));
    }

    @Test void searchReusesTheCityIndexUntilThePublicFeedChanges() {
        var db=compactDb();
        var json=new ObjectMapper();
        var search=new ProviderSearchService(new ExploreService(db,json,true),json,new SearchPopularity(db));
        db.update("INSERT INTO explore_city_versions VALUES ('omerga',1)");
        db.update("INSERT INTO explore_listings VALUES ('HALL',random_uuid(),false,'omerga',?)", """
            {"fields":{"Business name":"Parijat Palace","City / village":"Omerga","State":"Maharashtra"},"services":["Wedding"]}
            """);
        var first=search.search("Omerga","MH","parijta",java.util.List.of(),0,20);
        assertEquals(1,first.total());
        assertSame(first.items().get(0),search.search("Umarga","Maharashtra","palace",
                java.util.List.of("HALL"),0,20).items().get(0));
        assertEquals(0,search.search("Omerga","Karnataka","parijat",java.util.List.of(),0,20).total());
        db.update("DELETE FROM explore_listings");
        db.update("UPDATE explore_city_versions SET revision=revision+1 WHERE city_key='omerga'");
        assertEquals(0,search.search("Omerga","MH","parijta",java.util.List.of(),0,20).total());
    }

    @Test void ratingChangeRevalidatesBothFeedsAndNeverSharesReviewText() {
        var db=compactDb();
        var json=new ObjectMapper();
        var service=new ExploreService(db,json,true);
        db.update("INSERT INTO explore_city_versions VALUES ('omerga',1)");
        var id=java.util.UUID.randomUUID();
        // A profile UUID on its own cannot identify a service.
        for (String category:java.util.List.of("HALL","DJ")) {
            db.update("INSERT INTO explore_listings VALUES (?,?,false,'omerga',?)",category,id,
                    """
                    {"fields":{"Business name":"Provider","City / village":"Omerga"},"services":[]}
                    """);
            db.update("INSERT INTO provider_links VALUES (random_uuid(),?,?)",category,id);
        }
        var original=service.feed("Omerga","");
        var search=new ProviderSearchService(service,json,new SearchPopularity(db));
        var halls=java.util.List.of("HALL");
        assertEquals(0,search.search("Omerga","","provider",halls,0,20).items().get(0).reviewCount());
        var hall=service.feed("Omerga","","HALL");
        var dj=service.feed("Omerga","","DJ");
        for(int stars:new int[]{4,4,4,5}) {
            db.update("""
                    INSERT INTO provider_reviews
                    SELECT id,random_uuid(),?,'private text' FROM provider_links WHERE service='HALL'
                    """,stars);
        }
        // H2 does not run the PostgreSQL revision trigger.
        db.update("UPDATE explore_city_versions SET revision=revision+1 WHERE city_key='omerga'");
        var mixed=service.feed("Umarga","");
        var updated=service.feed("Omerga","","HALL");
        assertNotEquals(original.etag(),mixed.etag());
        assertNotEquals(hall.etag(),updated.etag());
        assertEquals(dj.etag(),service.feed("Omerga","","DJ").etag());
        var cards=json.readValue(mixed.body(),ExploreService.Listing[].class);
        assertEquals(2,cards.length);
        assertEquals(0,cards[0].reviewCount());
        assertEquals(0.0,cards[0].rating());
        assertEquals(4,cards[1].reviewCount());
        assertEquals(4.3,cards[1].rating());
        assertEquals(cards[1],search.search("Omerga","","provider",halls,0,20).items().get(0));
        assertEquals(cards[1],json.readValue(updated.body(),ExploreService.Listing[].class)[0]);
        assertFalse(new String(mixed.body(),java.nio.charset.StandardCharsets.UTF_8).contains("private text"));
        assertSame(mixed,service.feed("Omerga",""));
    }

    @Test void compactRowsAreReusedUntilAnyMatchingCityChanges() {
        var db=compactDb();
        var service = new ExploreService(db,new ObjectMapper(),true);
        var empty = service.feed("Omerga","MH");
        assertEquals("[]",new String(empty.body(),java.nio.charset.StandardCharsets.UTF_8));
        db.update("INSERT INTO explore_city_versions VALUES ('omerga',1)");
        db.update("INSERT INTO explore_listings VALUES ('HALL',random_uuid(),true,'omerga',?)", """
            {"fields":{"Business name":"Public hall","City / village":"Omerga","State":"Maharashtra"},"services":["Wedding"]}
            """);
        var original=service.feed("Omerga","Maharashtra");
        assertFalse(new ObjectMapper().readValue(original.body(),ExploreService.Listing[].class)[0].mediaResolved());
        assertNotEquals(empty.etag(),original.etag());
        assertSame(original,service.feed("Umarga","MH"));
        var hall=service.feed("Omerga","MH","HALL");
        assertSame(hall,service.feed("Umarga","Maharashtra"," hall "));
        assertEquals(original.etag(),hall.etag());
        assertEquals(empty.etag(),service.feed("Omerga","MH","DJ").etag());
        assertEquals(empty.etag(),service.feed("Omerga","Karnataka","HALL").etag());
        assertSame(original,service.feed("Omerga","MH"));
        assertEquals(empty.etag(),service.feed("Omerga","Karnataka").etag());
        db.update("INSERT INTO explore_city_versions VALUES ('other',2)");
        assertSame(original,service.feed("Omerga","MH"));
        db.update("INSERT INTO explore_listings VALUES ('DJ',random_uuid(),true,'umarga',?)", """
            {"fields":{"Business name":"Local DJ","City / village":"Umarga","State":"Maharashtra"},"services":["Music"]}
            """);
        db.update("INSERT INTO explore_city_versions VALUES ('umarga',1)");
        assertNotSame(original,service.feed("Omerga","MH"));
        assertNotEquals(empty.etag(),service.feed("Omerga","MH","DJ").etag());
        assertEquals(hall.etag(),service.feed("Omerga","MH","HALL").etag());
        assertNotEquals(hall.etag(),service.feed("Omerga","MH").etag());
        db.update("UPDATE explore_listings SET profile_data=? WHERE service='HALL'", """
                {"fields":{"Business name":"Public hall","City / village":"Omerga","State":"Maharashtra","Package count":"3"},
                 "albums":{"Cover image":["demo:royal"],"Business logo":["demo:peach"]},"services":["Wedding"]}
                """);
        db.update("UPDATE explore_city_versions SET revision=revision+1 WHERE city_key='omerga'");
        var updated=service.feed("Umarga","MH","HALL");
        assertNotEquals(hall.etag(),updated.etag());
        var cards=new ObjectMapper().readValue(updated.body(),ExploreService.Listing[].class);
        assertTrue(cards[0].mediaResolved());
        assertEquals(3,cards[0].packageCount());
        assertEquals("demo:royal",cards[0].cover());
        assertEquals("demo:peach",cards[0].avatar());
        assertSame(updated,service.feed("Omerga","MH","HALL"));
        db.update("UPDATE explore_listings SET profile_data=? WHERE service='HALL'", """
                {"fields":{"Business name":"Public hall","City / village":"Omerga","Package count":"0"},
                 "albums":{},"services":[]}
                """);
        db.update("UPDATE explore_city_versions SET revision=revision+1 WHERE city_key='omerga'");
        var missing=new ObjectMapper().readValue(service.feed("Omerga","MH","HALL").body(),ExploreService.Listing[].class)[0];
        assertTrue(missing.mediaResolved());
        assertEquals("",missing.cover());
        assertEquals("",missing.avatar());
        db.update("DELETE FROM explore_listings");
        db.update("UPDATE explore_city_versions SET revision=revision+1 WHERE city_key='omerga'");
        assertEquals(empty.etag(),service.feed("Umarga","MH").etag());
        assertEquals(empty.etag(),service.feed("Umarga","MH","HALL").etag());
    }
}
