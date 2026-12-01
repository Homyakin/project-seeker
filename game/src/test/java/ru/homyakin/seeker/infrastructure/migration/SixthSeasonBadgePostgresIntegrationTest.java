package ru.homyakin.seeker.infrastructure.migration;

import java.sql.Connection;
import java.sql.SQLException;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import liquibase.Contexts;
import liquibase.LabelExpression;
import liquibase.Liquibase;
import liquibase.database.DatabaseFactory;
import liquibase.database.jvm.JdbcConnection;
import liquibase.exception.LiquibaseException;
import liquibase.resource.ClassLoaderResourceAccessor;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.postgresql.ds.PGSimpleDataSource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;

@EnabledIfEnvironmentVariable(named = "SEEKER_POSTGRES_TEST_URL", matches = ".+")
class SixthSeasonBadgePostgresIntegrationTest {
    private static final String AWARD_FILE = "2026-12-01_03_award-sixth-season-badges.xml";
    private static final LocalDateTime START = LocalDateTime.of(2026, 5, 24, 0, 0);
    private static final LocalDateTime END = LocalDateTime.of(2026, 12, 1, 15, 0);
    private static final LocalDateTime DURING_SEASON = START.plusDays(10);
    private static final List<String> PRESERVED_TABLES = List.of(
        "badge", "personage", "pgroup", "season", "personage_equipment_loadout", "anomaly_rating",
        "season_personage_stats", "season_pgroup_stats", "season_pgroup_personage_stats",
        "event", "launched_event", "personage_to_event", "launched_event_to_pgroup",
        "world_raid_template", "world_raid_launched"
    );

    private PGSimpleDataSource adminSource;
    private SingleConnectionDataSource source;
    private JdbcTemplate jdbc;
    private String schema;

    @BeforeEach
    void setUp() throws SQLException {
        schema = "sixth_badge_" + UUID.randomUUID().toString().replace("-", "");
        adminSource = dataSource();
        new JdbcTemplate(adminSource).execute("CREATE SCHEMA " + schema);
        final var schemaSource = dataSource();
        schemaSource.setCurrentSchema(schema);
        source = new SingleConnectionDataSource(schemaSource.getConnection(), true);
        jdbc = new JdbcTemplate(source);
        jdbc.execute("SET TIME ZONE 'UTC'");
        Assertions.assertEquals("UTC", jdbc.queryForObject("SHOW timezone", String.class));
    }

    @AfterEach
    void tearDown() {
        if (source != null) {
            source.destroy();
        }
        if (adminSource != null && schema != null) {
            new JdbcTemplate(adminSource).execute("DROP SCHEMA IF EXISTS " + schema + " CASCADE");
        }
    }

    @Test
    void completeMainChangelogWorksOnAnEmptyDatabaseWithoutBadgeDefinitions() throws Exception {
        migrate(false);

        Assertions.assertEquals(7, jdbc.queryForObject("SELECT number FROM season WHERE end_date IS NULL", Integer.class));
        Assertions.assertEquals(0, count("personage_available_badge"));
        Assertions.assertEquals(0, count("pgroup_to_badge"));
        Assertions.assertEquals(1, appliedAwards());
        final var seasons = tableSnapshot("season");
        migrate(false);
        Assertions.assertEquals(seasons, tableSnapshot("season"));
        Assertions.assertEquals(1, appliedAwards());
    }

    @Test
    void awardsOnlyQualifiedSeasonSixParticipantsAndPreservesCurrentProgressAndActiveBadges() throws Exception {
        migrate(true);
        seedAccountsAndDefinitions();
        addSixthSeasonBadge();
        seedHistory();
        jdbc.execute("""
            INSERT INTO personage_available_badge VALUES (210, 10002, true);
            UPDATE personage_available_badge SET is_active = false WHERE personage_id = 210 AND badge_id = 10001;
            INSERT INTO pgroup_to_badge VALUES (307, 10002);
            UPDATE pgroup SET active_badge_id = 10002 WHERE id = 307;
            """);
        final var preserved = preservedSnapshot();
        final var activePersonalBadges = querySnapshot("""
            SELECT to_jsonb(b) AS value FROM personage_available_badge b WHERE is_active
            """);

        migrate(false);

        Assertions.assertEquals(List.of(201L, 203L, 205L, 206L, 210L, 211L, 213L, 217L, 220L), jdbc.queryForList("""
            SELECT personage_id FROM personage_available_badge WHERE badge_id = 10002 ORDER BY personage_id
            """, Long.class));
        Assertions.assertEquals(List.of(301L, 303L, 305L, 307L), jdbc.queryForList("""
            SELECT pgroup_id FROM pgroup_to_badge WHERE badge_id = 10002 ORDER BY pgroup_id
            """, Long.class));
        Assertions.assertEquals(activePersonalBadges, querySnapshot("""
            SELECT to_jsonb(b) AS value FROM personage_available_badge b WHERE is_active
            """));
        Assertions.assertEquals(preserved, preservedSnapshot(), "Awarding badges must not repeat the wipe or alter battle history");
        Assertions.assertEquals(20, jdbc.queryForObject("""
            SELECT count(*) FROM personage_available_badge WHERE badge_id = 10001
            """, Integer.class));
        Assertions.assertEquals(8, jdbc.queryForObject("SELECT count(*) FROM pgroup_to_badge WHERE badge_id = 10001", Integer.class));

        final var personalBadges = tableSnapshot("personage_available_badge");
        final var groupBadges = tableSnapshot("pgroup_to_badge");
        migrate(false);
        Assertions.assertEquals(personalBadges, tableSnapshot("personage_available_badge"));
        Assertions.assertEquals(groupBadges, tableSnapshot("pgroup_to_badge"));
        Assertions.assertEquals(preserved, preservedSnapshot());
    }

    @Test
    void missingBadgeStopsTheSecondReleaseAndCanBeRetriedAfterLoadingTheDefinition() throws Exception {
        migrate(true);
        seedAccountsAndDefinitions();
        participate(201, 1, 3, DURING_SEASON, 20);
        final var preserved = preservedSnapshot();

        Assertions.assertThrows(LiquibaseException.class, () -> migrate(false));

        Assertions.assertEquals(0, appliedAwards());
        Assertions.assertEquals(preserved, preservedSnapshot());
        Assertions.assertEquals(0, jdbc.queryForObject("""
            SELECT count(*) FROM personage_available_badge b JOIN badge ON badge.id = b.badge_id WHERE badge.code = 'sixth-season'
            """, Integer.class));
        addSixthSeasonBadge();
        migrate(false);
        Assertions.assertEquals(1, appliedAwards());
        Assertions.assertEquals(List.of(201L), jdbc.queryForList("""
            SELECT personage_id FROM personage_available_badge WHERE badge_id = 10002
            """, Long.class));
    }

    private void seedAccountsAndDefinitions() {
        jdbc.execute("""
            UPDATE season SET start_date = '2026-05-24 00:00:00+03', end_date = '2026-12-01 15:00:00+03' WHERE number = 6;
            UPDATE season SET start_date = '2026-12-01 15:00:00+03', end_date = NULL WHERE number = 7;
            INSERT INTO badge (id, code, locale) VALUES (10001, 'badge-test-base', '{}');
            INSERT INTO pgroup (
                id, is_active, init_date, next_event_date, next_rumor_date, event_intervals_setting,
                time_zone_setting, name, active_badge_id, raid_level, effective_tax, last_tax_update
            ) SELECT id, true, NOW(), NOW(), NOW(), '{}', '+03:00', 'Badge group ' || id, 10001, 17, 99, NOW()
              FROM generate_series(301, 308) AS id;
            INSERT INTO personage (
                id, name, money, last_energy_change, energy, effects, storm_shards, member_pgroup_id,
                energy_recovery_notification_time, battle_position, targeting_tactic, online_streak
            ) SELECT id, 'Badge seeker ' || id, 451, NOW(), 83, '{"effects":{}}', 7, 301, NULL, 'BACK', 'THREAT', 50
              FROM generate_series(201, 220) AS id;
            INSERT INTO personage_available_badge SELECT id, 10001, true FROM personage;
            INSERT INTO pgroup_to_badge SELECT id, 10001 FROM pgroup;
            INSERT INTO season_personage_stats (season_number, personage_id, quests_success, quests_total)
                VALUES (6, 201, 30, 40), (7, 201, 4, 5);
            INSERT INTO season_pgroup_stats (season_number, pgroup_id, raids_success, raids_total, raid_points)
                VALUES (6, 301, 25, 35, 40), (7, 301, 2, 3, 5);
            INSERT INTO season_pgroup_personage_stats (
                season_number, pgroup_id, personage_id, raids_success, raids_total, outpost_building_materials
            ) VALUES (7, 301, 201, 2, 3, 25);
            INSERT INTO personage_equipment_loadout (
                personage_id, name, item_ids, default_event_type_ids, battle_position, targeting_tactic
            ) VALUES (201, 'New season', ARRAY[]::bigint[], ARRAY[1], 'BACK', 'THREAT');
            INSERT INTO anomaly_rating (pgroup_id, rating) VALUES (301, 1130);
            INSERT INTO event (id, type_id, is_enabled, code) VALUES
                (10001, 1, true, 'badge-raid'), (10002, 2, true, 'badge-quest'),
                (10003, 3, true, 'badge-world'), (10004, 4, true, 'badge-duel'), (10005, 5, true, 'badge-anomaly');
            INSERT INTO world_raid_template VALUES (10003, '{}', '{}');
            """);
    }

    private void addSixthSeasonBadge() {
        jdbc.update("INSERT INTO badge (id, code, locale) VALUES (10002, 'sixth-season', '{}')");
    }

    private void seedHistory() {
        participate(201, 1, 3, DURING_SEASON, 20);
        participate(202, 1, 3, DURING_SEASON, 19);
        participate(203, 1, 3, DURING_SEASON, 19);
        participate(203, 2, 3, DURING_SEASON, 20);
        participate(204, 1, 3, DURING_SEASON, 19);
        participate(204, 2, 3, DURING_SEASON, 19);
        participate(205, 1, 3, DURING_SEASON, 10);
        participate(205, 1, 2, DURING_SEASON, 10);
        participate(206, 1, 3, DURING_SEASON, 18);
        participate(206, 1, 3, START, 1);
        participate(206, 1, 3, END.minusSeconds(1), 1);
        participate(207, 1, 3, DURING_SEASON, 19);
        participate(207, 1, 3, END, 1);
        participate(208, 1, 3, DURING_SEASON, 19);
        participate(208, 1, 3, START.minusSeconds(1), 1);
        participate(209, 1, 3, DURING_SEASON, 19);
        for (final int status : List.of(0, 1, 4, 5)) {
            participate(209, 1, status, DURING_SEASON, 1);
        }
        participate(209, 1, 3, END.plusDays(1), 20);
        participateInAnomaly(209, 5, END.minusHours(1), END.plusHours(1));
        participateInAnomaly(209, 3, END, END.plusHours(2));
        participate(210, 1, 3, DURING_SEASON, 20);
        for (int personage = 211; personage <= 217; personage++) {
            participate(personage, 1, 3, DURING_SEASON, 19);
        }
        participateInWorld(211, 3, 3, START.minusHours(1), START);
        participateInWorld(212, 3, 3, END.minusHours(1), END);
        participate(213, 5, 3, DURING_SEASON, 1);
        participate(214, 4, 3, DURING_SEASON, 20);
        participateInWorld(215, 3, 2, DURING_SEASON, null);
        participate(216, 3, 3, DURING_SEASON, 1);
        participateInWorld(217, 2, 4, DURING_SEASON, DURING_SEASON.plusHours(1));
        participate(218, 1, 3, DURING_SEASON, 18);
        final long repeatedWorld = participateInWorld(218, 3, 3, DURING_SEASON, DURING_SEASON.plusHours(1));
        addWorldResult(repeatedWorld, 4, DURING_SEASON.plusHours(2));
        participate(219, 1, 3, DURING_SEASON, 19);
        participateInWorld(219, 4, 3, DURING_SEASON, DURING_SEASON.plusHours(1));
        participate(220, 1, 3, DURING_SEASON, 19);
        participateInAnomaly(220, 3, END.minusHours(1), END.plusHours(1));

        groupParticipate(301, 1, 3, DURING_SEASON, 21);
        groupParticipate(302, 1, 3, DURING_SEASON, 20);
        groupParticipate(302, 1, 2, DURING_SEASON, 1);
        groupParticipate(303, 1, 3, DURING_SEASON, 20);
        groupParticipate(303, 1, 2, DURING_SEASON, 2);
        groupParticipate(304, 1, 3, DURING_SEASON, 20);
        for (final int type : List.of(2, 3, 4, 5)) {
            groupParticipate(304, type, 3, DURING_SEASON, 2);
        }
        groupParticipate(305, 1, 3, DURING_SEASON, 20);
        groupParticipate(305, 1, 3, START, 1);
        groupParticipate(306, 1, 3, DURING_SEASON, 20);
        groupParticipate(306, 1, 3, END, 1);
        groupParticipate(306, 1, 3, START.minusSeconds(1), 1);
        for (final int status : List.of(0, 1, 4, 5)) {
            groupParticipate(306, 1, status, DURING_SEASON, 1);
        }
        groupParticipate(306, 1, 3, END.plusDays(1), 21);
        groupParticipate(307, 1, 3, DURING_SEASON, 21);
        groupParticipate(308, 1, 3, DURING_SEASON, 20);
    }

    private void participate(long personage, int type, int status, LocalDateTime end, int count) {
        for (int index = 0; index < count; index++) {
            final long launched = launch(type, status, end);
            jdbc.update("""
                INSERT INTO personage_to_event (personage_id, launched_event_id, personage_params) VALUES (?, ?, '{}')
                """, personage, launched);
        }
    }

    private void groupParticipate(long group, int type, int status, LocalDateTime end, int count) {
        for (int index = 0; index < count; index++) {
            jdbc.update("INSERT INTO launched_event_to_pgroup (pgroup_id, launched_event_id) VALUES (?, ?)",
                group, launch(type, status, end));
        }
    }

    private long participateInWorld(long personage, int eventStatus, int worldStatus, LocalDateTime deadline, LocalDateTime end) {
        final long launched = launch(3, eventStatus, deadline);
        jdbc.update("""
            INSERT INTO personage_to_event (personage_id, launched_event_id, personage_params) VALUES (?, ?, '{}')
            """, personage, launched);
        addWorldResult(launched, worldStatus, end);
        return launched;
    }

    private void participateInAnomaly(long personage, int status, LocalDateTime start, LocalDateTime deadline) {
        final long launched = launch(5, status, deadline);
        jdbc.update("UPDATE launched_event SET start_date = ? WHERE id = ?", start, launched);
        jdbc.update("""
            INSERT INTO personage_to_event (personage_id, launched_event_id, personage_params) VALUES (?, ?, '{}')
            """, personage, launched);
    }

    private void addWorldResult(long launched, int status, LocalDateTime end) {
        final var start = end == null ? DURING_SEASON.minusHours(1) : end.minusHours(1);
        jdbc.update("""
            INSERT INTO world_raid_launched (
                event_id, start_date, end_date, status_id, info, contribution, required_contribution, fund, launched_event_id
            ) VALUES (10003, ?, ?, ?, '{}', 100, 100, 4250, ?)
            """, start, end, status, launched);
    }

    private long launch(int type, int status, LocalDateTime end) {
        return jdbc.queryForObject("""
            INSERT INTO launched_event (event_id, start_date, end_date, status_id, event_params)
            VALUES (?, ?, ?, ?, '{}') RETURNING id
            """, Long.class, 10000 + type, end.minusHours(1), end, status);
    }

    private Map<String, String> preservedSnapshot() {
        final var result = new LinkedHashMap<String, String>();
        for (final var table : PRESERVED_TABLES) {
            result.put(table, tableSnapshot(table));
        }
        return result;
    }

    private String tableSnapshot(String table) {
        return querySnapshot("SELECT to_jsonb(t) AS value FROM " + table + " t");
    }

    private String querySnapshot(String query) {
        return jdbc.queryForObject("""
            SELECT COALESCE(jsonb_agg(value ORDER BY value::text), '[]'::jsonb)::text FROM (
            """ + query + ") snapshot", String.class);
    }

    private int count(String table) {
        return jdbc.queryForObject("SELECT count(*) FROM " + table, Integer.class);
    }

    private int appliedAwards() {
        return jdbc.queryForObject("SELECT count(*) FROM databasechangelog WHERE id = 'award-sixth-season-badges'", Integer.class);
    }

    private void migrate(boolean beforeAward) throws Exception {
        try (Connection connection = source.getConnection()) {
            final var database = DatabaseFactory.getInstance().findCorrectDatabaseImplementation(new JdbcConnection(connection));
            database.setDefaultSchemaName(schema);
            try (final var accessor = new ClassLoaderResourceAccessor();
                 final var liquibase = new Liquibase("migrations/main-changelog.xml", accessor, database)) {
                if (beforeAward) {
                    Assertions.assertTrue(liquibase.getDatabaseChangeLog().getChangeSets().stream()
                        .anyMatch(change -> change.getFilePath().endsWith(AWARD_FILE)));
                    final int count = (int) liquibase.listUnrunChangeSets(new Contexts(), new LabelExpression()).stream()
                        .takeWhile(change -> !change.getFilePath().endsWith(AWARD_FILE)).count();
                    if (count > 0) {
                        liquibase.update(count, new Contexts(), new LabelExpression());
                    }
                } else {
                    liquibase.update(new Contexts(), new LabelExpression());
                }
            }
        }
    }

    private static PGSimpleDataSource dataSource() {
        final var result = new PGSimpleDataSource();
        result.setUrl(System.getenv("SEEKER_POSTGRES_TEST_URL"));
        result.setUser(environmentOrDefault("SEEKER_POSTGRES_TEST_USER", "dev"));
        result.setPassword(environmentOrDefault("SEEKER_POSTGRES_TEST_PASSWORD", "dev"));
        return result;
    }

    private static String environmentOrDefault(String name, String fallback) {
        final var value = System.getenv(name);
        return value == null || value.isBlank() ? fallback : value;
    }
}
