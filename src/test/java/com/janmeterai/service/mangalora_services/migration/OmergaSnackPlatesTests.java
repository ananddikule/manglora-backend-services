package com.janmeterai.service.mangalora_services.migration;

import com.janmeterai.service.mangalora_services.serviceimpl.CatererOptions;
import java.util.UUID;
import liquibase.integration.spring.SpringLiquibase;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import tools.jackson.databind.json.JsonMapper;
import static org.junit.jupiter.api.Assertions.*;

class OmergaSnackPlatesTests {
    private final DriverManagerDataSource source = new DriverManagerDataSource(
            "jdbc:h2:mem:" + UUID.randomUUID() + ";MODE=PostgreSQL;DB_CLOSE_DELAY=-1", "sa", "");
    private final JdbcTemplate db = new JdbcTemplate(source);

    private void migrate(String file, String context) throws Exception {
        var migration = new SpringLiquibase();
        migration.setDataSource(source);
        migration.setChangeLog("classpath:db/changelog/" + file);
        migration.setContexts(context);
        migration.afterPropertiesSet();
    }

    @Test void schemaUpgradeAfterOptionalImportRelinksOnlyOriginalDemoKitchens() throws Exception {
        String snacks = "071-omerga-snack-plates.yaml";
        migrate("016-caterers.sql", "schema");
        migrate(snacks, "schema");
        migrate("017-omerga-caterers.sql", "omerga-demo");
        // Simulate the original pinned data, an edited profile and a non-demo profile.
        db.update("UPDATE caterer_profiles SET version=1");
        db.update("UPDATE caterer_profiles SET version=2 WHERE profile_data LIKE '%Tulsi Caterers%'");
        db.update("UPDATE caterer_profiles SET demo=FALSE WHERE profile_data LIKE '%Amrai Banquets%'");
        var options = new CatererOptions(db, JsonMapper.shared());
        options.run(null);
        migrate(snacks, "schema");
        options.run(null);
        migrate(snacks, "schema");

        // Sahyadri also remains untouched until its version matches the party menu fixture.
        assertEquals(7, db.queryForObject("""
                SELECT COUNT(*) FROM caterer_profiles WHERE version=2 AND demo=TRUE
                  AND profile_data LIKE '%"snackPlate/Meal":"Snacks"%'
                """, Integer.class));
        assertEquals(7, db.queryForObject("""
                SELECT COUNT(*) FROM caterer_option_links WHERE option_group='Meal' AND option_key='snacks'
                """, Integer.class));
        assertEquals(0, db.queryForObject("""
                SELECT COUNT(*) FROM caterer_profiles WHERE profile_data LIKE '%snackPlate/Meal%'
                  AND (demo=FALSE OR profile_data LIKE '%Tulsi Caterers%' OR profile_data LIKE '%Sahyadri Kitchen%')
                """, Integer.class));
        assertEquals(10, db.queryForObject("""
                SELECT COUNT(*) FROM caterer_option_links WHERE option_group='Meal' AND option_key='breakfast'
                """, Integer.class));
    }
}
