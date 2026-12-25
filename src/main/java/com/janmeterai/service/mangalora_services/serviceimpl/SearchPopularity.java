package com.janmeterai.service.mangalora_services.serviceimpl;

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Daily totals for confirmed category searches, without queries or account identifiers. */
@Service
public class SearchPopularity {
    private static final ZoneId ZONE=ZoneId.of("Asia/Kolkata");
    private static final String INCREMENT="""
            UPDATE search_category_daily SET searches=searches+1
            WHERE city_key=? AND search_day=? AND state_key=? AND service=?
            """;
    private final JdbcTemplate db;

    public SearchPopularity(JdbcTemplate db) {
        this.db=db;
    }

    @Transactional
    public void record(String cityKey,String stateKey,String service) {
        Object[] key={cityKey,LocalDate.now(ZONE),stateKey,service};
        // One atomic UPDATE for an existing counter. If another transaction creates
        // today's row first, increment its count instead of overwriting or losing a hit.
        if(db.update(INCREMENT,key)>0)return;
        if(db.update("""
                INSERT INTO search_category_daily(city_key,search_day,state_key,service,searches)
                VALUES (?,?,?,?,1) ON CONFLICT DO NOTHING
                """,key)==0)db.update(INCREMENT,key);
    }

    public List<String> ranked(String cityKey,String stateKey) {
        LocalDate today=LocalDate.now(ZONE);
        return db.queryForList("""
                SELECT service FROM search_category_daily
                WHERE city_key=? AND search_day BETWEEN ? AND ?
                    AND (?='' OR state_key=?)
                GROUP BY service ORDER BY SUM(searches) DESC,service
                """,String.class,cityKey,today.minusDays(29),today,stateKey,stateKey);
    }
}
