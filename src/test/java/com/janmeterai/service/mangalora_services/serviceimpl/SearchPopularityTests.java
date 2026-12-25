package com.janmeterai.service.mangalora_services.serviceimpl;

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;
import static org.junit.jupiter.api.Assertions.*;

class SearchPopularityTests {
    private final JdbcTemplate db;
    private final SearchPopularity popularity;

    SearchPopularityTests() {
        var dataSource=new DriverManagerDataSource(
                "jdbc:h2:mem:popularity_"+UUID.randomUUID()+";MODE=PostgreSQL;DB_CLOSE_DELAY=-1");
        new ResourceDatabasePopulator(new ClassPathResource(
                "db/changelog/061-search-popularity.sql")).execute(dataSource);
        db=new JdbcTemplate(dataSource);
        popularity=new SearchPopularity(db);
    }

    @Test void ranksForOneCityWithOptionalStateAndStableTies() {
        assertTrue(popularity.ranked("omerga","").isEmpty());
        popularity.record("omerga","maharashtra","HALL");
        popularity.record("omerga","maharashtra","DJ");
        popularity.record("omerga","other","HALL");
        popularity.record("omerga","","CAKES");
        popularity.record("pune","maharashtra","TENT");
        assertEquals(List.of("DJ","HALL"),popularity.ranked("omerga","maharashtra"));
        assertEquals(List.of("HALL","CAKES","DJ"),popularity.ranked("omerga",""));
        assertEquals(List.of("TENT"),popularity.ranked("pune",""));
    }

    @Test void sumsOnlyTodayAndThePreviousTwentyNineIndianCalendarDays() {
        LocalDate today=LocalDate.now(ZoneId.of("Asia/Kolkata"));
        String insert="INSERT INTO search_category_daily VALUES ('omerga',?,'maharashtra',?,?)";
        db.update(insert,today.minusDays(30),"CAKES",100);
        db.update(insert,today.minusDays(29),"TENT",2);
        db.update(insert,today.minusDays(1),"DJ",2);
        db.update(insert,today.plusDays(1),"HALL",100);
        popularity.record("omerga","maharashtra","TENT");
        assertEquals(List.of("TENT","DJ"),popularity.ranked("omerga","maharashtra"));
    }

    @Test void concurrentSearchesIncrementOneDailyCounter() throws Exception {
        var workers=Executors.newFixedThreadPool(4);
        try {
            var writes=IntStream.range(0,32).mapToObj(i->workers.submit(
                    ()->popularity.record("omerga","maharashtra","HALL"))).toList();
            for(Future<?> write:writes)write.get();
            assertEquals(32L,db.queryForObject("SELECT searches FROM search_category_daily",Long.class));
        } finally {
            workers.shutdownNow();
        }
    }
}
