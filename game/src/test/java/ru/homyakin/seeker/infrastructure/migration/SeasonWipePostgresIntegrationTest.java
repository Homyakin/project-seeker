package ru.homyakin.seeker.infrastructure.migration;

import com.fasterxml.jackson.dataformat.toml.TomlMapper;
import com.fasterxml.jackson.datatype.jdk8.Jdk8Module;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import liquibase.Contexts;
import liquibase.LabelExpression;
import liquibase.Liquibase;
import liquibase.database.DatabaseFactory;
import liquibase.database.jvm.JdbcConnection;
import liquibase.resource.ClassLoaderResourceAccessor;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.postgresql.ds.PGSimpleDataSource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;
import ru.homyakin.seeker.game.event.world_raid.entity.WorldRaidBattleGenerator;
import ru.homyakin.seeker.game.item.ItemCatalogService;
import ru.homyakin.seeker.game.item.database.ItemModifierDao;
import ru.homyakin.seeker.game.item.database.ItemObjectDao;
import ru.homyakin.seeker.infrastructure.init.saving_models.WorldRaids;
import ru.homyakin.seeker.utils.JsonUtils;

/** Exercises the release migration only in a disposable schema, without starting the game. */
@EnabledIfEnvironmentVariable(named = "SEEKER_POSTGRES_TEST_URL", matches = ".+")
class SeasonWipePostgresIntegrationTest {
    private static final String WIPE_FILE = "2026-12-01_01_start-season-7.xml";
    private static final String BADGE_AWARD_FILE = "2026-12-01_03_award-sixth-season-badges.xml";
    private static final List<String> PRESERVED_TABLES = List.of(
        "usertg", "usertg_referer", "pgroup_to_personage", "badge", "personage_available_badge", "pgroup_to_badge",
        "season_personage_stats", "season_pgroup_stats", "season_pgroup_personage_stats",
        "season_pgroup_outpost_build_contribution", "event",
        "personage_to_event", "launched_event_to_pgroup", "event_battle_log", "pgroup_battle_result", "duel", "anomaly",
        "world_raid_research", "world_raid_launched_pgroup", "world_raid_launched_tg"
    );

    private PGSimpleDataSource adminSource;
    private SingleConnectionDataSource source;
    private JdbcTemplate jdbc;
    private String schema;

    @BeforeEach
    void setUp() throws SQLException {
        schema = "season_wipe_" + UUID.randomUUID().toString().replace("-", "");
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
    void startsSeasonSevenOnAnEmptyDatabaseWithoutAwardingBadges() throws Exception {
        migrate(false);
        loadCatalog();

        assertSeasonBoundary();
        Assertions.assertEquals(0, count("personage"));
        Assertions.assertEquals(0, count("item"));
        Assertions.assertEquals(0, count("personage_equipment_loadout"));
        Assertions.assertEquals(0, count("personage_available_badge"));
        Assertions.assertEquals(0, count("pgroup_to_badge"));
        final var seasons = tableSnapshot("season");
        migrate(false);
        loadCatalog();
        Assertions.assertEquals(seasons, tableSnapshot("season"));
    }

    @Test
    void resetsProgressPreservesHistoryAndDoesNotWipeNewProgressOnRestart() throws Exception {
        migrate(true);
        seedSeasonSix();
        final var preserved = preservedSnapshot();
        final var people = querySnapshot("""
            SELECT to_jsonb(p) - ARRAY[
                'money', 'storm_shards', 'energy', 'effects', 'last_energy_change', 'energy_recovery_notification_time'
            ] AS value FROM personage p
            """);
        final var groups = querySnapshot("""
            SELECT to_jsonb(p) - ARRAY['raid_level', 'effective_tax', 'last_tax_update'] AS value FROM pgroup p
            """);
        final var completedEvents = querySnapshot("SELECT to_jsonb(e) AS value FROM launched_event e WHERE status_id != 0");
        final var completedWorld = querySnapshot("SELECT to_jsonb(w) AS value FROM world_raid_launched w WHERE status_id = 3");
        final long oldItemId = jdbc.queryForObject("SELECT max(id) FROM item", Long.class);

        migrate(false);
        loadCatalog();

        assertSeasonBoundary();
        Assertions.assertEquals(preserved, preservedSnapshot(), "Accounts, badges, season totals and battle history must survive");
        Assertions.assertEquals(people, querySnapshot("""
            SELECT to_jsonb(p) - ARRAY[
                'money', 'storm_shards', 'energy', 'effects', 'last_energy_change', 'energy_recovery_notification_time'
            ] AS value FROM personage p
            """));
        Assertions.assertEquals(groups, querySnapshot("""
            SELECT to_jsonb(p) - ARRAY['raid_level', 'effective_tax', 'last_tax_update'] AS value FROM pgroup p
            """));
        Assertions.assertEquals(completedEvents, querySnapshot("""
            SELECT to_jsonb(e) AS value FROM launched_event e WHERE id IN (10001, 10002, 10007, 10009)
            """));
        Assertions.assertEquals(completedWorld, querySnapshot("SELECT to_jsonb(w) AS value FROM world_raid_launched w WHERE id = 10003"));
        Assertions.assertEquals(0, jdbc.queryForObject("""
            SELECT count(*) FROM world_raid_launched WHERE status_id IN (1, 2) AND info::jsonb IS DISTINCT FROM ?::jsonb
            """, Integer.class, productionDragonInfo()));
        assertResetState();

        final long newItemId = jdbc.queryForObject("""
            INSERT INTO item (item_object_id, rarity, personage_id, is_equipped, enhance_level)
            VALUES ((SELECT id FROM item_object WHERE code = 'sword'), 1, 201, true, 1) RETURNING id
            """, Long.class);
        Assertions.assertTrue(newItemId > oldItemId, "The wipe must not reuse old item identifiers");
        jdbc.update("UPDATE personage SET money = 451, storm_shards = 7, energy = 83 WHERE id = 201");
        jdbc.update("UPDATE pgroup SET raid_level = 11 WHERE id = 301");
        jdbc.update("INSERT INTO anomaly_rating (pgroup_id, rating) VALUES (303, 1040)");
        jdbc.update("""
            UPDATE world_raid_launched
            SET info = jsonb_set(info::jsonb, '{personages,0,health}',
                to_jsonb((info #>> '{personages,0,health}')::int - 1))::json
            WHERE id = 10001
            """);
        jdbc.update("""
            INSERT INTO personage_equipment_loadout (
                personage_id, name, item_ids, default_event_type_ids, battle_position, targeting_tactic
            ) VALUES (201, 'New season', ARRAY[?]::bigint[], ARRAY[1], 'BACK', 'THREAT')
            """, newItemId);
        final var newProgress = Map.of(
            "personage", tableSnapshot("personage"), "pgroup", tableSnapshot("pgroup"), "item", tableSnapshot("item"),
            "loadout", tableSnapshot("personage_equipment_loadout"), "rating", tableSnapshot("anomaly_rating"),
            "season", tableSnapshot("season"), "world", tableSnapshot("world_raid_launched")
        );

        migrate(false);
        loadCatalog();

        Assertions.assertEquals(newProgress, Map.of(
            "personage", tableSnapshot("personage"), "pgroup", tableSnapshot("pgroup"), "item", tableSnapshot("item"),
            "loadout", tableSnapshot("personage_equipment_loadout"), "rating", tableSnapshot("anomaly_rating"),
            "season", tableSnapshot("season"), "world", tableSnapshot("world_raid_launched")
        ));
        Assertions.assertEquals(preserved, preservedSnapshot());
    }

    private void loadCatalog() {
        final var json = new JsonUtils();
        new ItemCatalogService(new ItemObjectDao(source, json), new ItemModifierDao(source, json)).load();
    }

    private void assertSeasonBoundary() {
        Assertions.assertEquals(1, jdbc.queryForObject("SELECT count(*) FROM season WHERE end_date IS NULL", Integer.class));
        Assertions.assertEquals(7, jdbc.queryForObject("SELECT number FROM season WHERE end_date IS NULL", Integer.class));
        Assertions.assertEquals(Boolean.TRUE, jdbc.queryForObject("""
            SELECT old.end_date = current.start_date
            FROM season old CROSS JOIN season current WHERE old.number = 6 AND current.number = 7
            """, Boolean.class));
    }

    private void assertResetState() {
        Assertions.assertEquals(0, jdbc.queryForObject("""
            SELECT count(*) FROM personage p CROSS JOIN season s WHERE s.number = 7 AND (
                money != 300 OR storm_shards != 0 OR energy != 100 OR effects::jsonb != '{"effects":{}}'::jsonb
                OR energy_recovery_notification_time IS NOT NULL
                OR last_energy_change != s.start_date AT TIME ZONE 'Europe/Moscow'
            )
            """, Integer.class));
        for (final var table : List.of(
            "item", "personage_equipment_loadout", "personage_random", "usertg_state", "everyday_spin", "group_leaved_members"
        )) {
            Assertions.assertEquals(0, count(table), table + " must be cleared");
        }
        Assertions.assertEquals(0, jdbc.queryForObject("SELECT count(*) FROM pgroup WHERE raid_level != 10", Integer.class));
        Assertions.assertEquals(2, count("anomaly_rating"));
        Assertions.assertEquals(0, jdbc.queryForObject("SELECT count(*) FROM anomaly_rating WHERE rating != 1000", Integer.class));
        Assertions.assertEquals(List.of(2, 1, 1), jdbc.queryForList("SELECT effective_tax FROM pgroup ORDER BY id", Integer.class));
        Assertions.assertEquals(0, jdbc.queryForObject("SELECT count(*) FROM pgroup WHERE last_tax_update IS NOT NULL", Integer.class));
        Assertions.assertEquals(List.of(1, 1, 0), jdbc.queryForList("SELECT level FROM pgroup_outpost ORDER BY pgroup_id", Integer.class));
        Assertions.assertEquals(1, jdbc.queryForObject("SELECT count(*) FROM pgroup_outpost WHERE progress IS NOT NULL", Integer.class));
        Assertions.assertEquals(303L, jdbc.queryForObject("SELECT pgroup_id FROM pgroup_outpost WHERE progress IS NOT NULL", Long.class));
        Assertions.assertEquals("{\"materials\": 25}", jdbc.queryForObject("""
            SELECT progress::text FROM pgroup_outpost WHERE pgroup_id = 303 AND building_id = 1
            """, String.class));
        Assertions.assertEquals(List.of(303L), jdbc.queryForList("SELECT pgroup_id FROM pgroup_outpost_building_contribution", Long.class));
        Assertions.assertEquals(25, jdbc.queryForObject("SELECT materials FROM pgroup_outpost_building_contribution", Integer.class));
        Assertions.assertEquals(1, jdbc.queryForObject("SELECT count(*) FROM launched_event WHERE status_id = 0", Integer.class));
        Assertions.assertEquals(3, jdbc.queryForObject("SELECT count(*) FROM launched_event WHERE status_id = 5", Integer.class));
        Assertions.assertEquals(0, jdbc.queryForObject("""
            SELECT count(*) FROM launched_event e CROSS JOIN season s WHERE s.number = 7 AND e.status_id = 5
                AND e.end_date IS DISTINCT FROM s.start_date AT TIME ZONE 'Europe/Moscow'
            """, Integer.class));
        Assertions.assertEquals(2, jdbc.queryForObject("""
            SELECT count(*) FROM world_raid_launched WHERE status_id IN (1, 2)
            """, Integer.class));
        Assertions.assertEquals(0, jdbc.queryForObject("""
            SELECT count(*) FROM pg_indexes WHERE schemaname = ? AND indexname = 'wipe_item_result_reference_idx'
            """, Integer.class, schema));
        Assertions.assertEquals(0, jdbc.queryForObject("""
            SELECT count(*) FROM personage_raid_result WHERE generated_item_id IS NOT NULL
            """, Integer.class));
        Assertions.assertEquals(2, count("personage_raid_result"));
        Assertions.assertEquals(List.of(6, 6, 6, 4, 5, 6), jdbc.queryForList(
            "SELECT status FROM contraband_chest ORDER BY id", Integer.class
        ));
        Assertions.assertEquals(0, jdbc.queryForObject("""
            SELECT count(*) FROM contraband_chest c CROSS JOIN season s
            WHERE s.number = 7 AND c.id <= 3 AND c.processed_at IS DISTINCT FROM s.start_date AT TIME ZONE 'Europe/Moscow'
            """, Integer.class));
        Assertions.assertEquals(List.of(3, 2, 3, 5, 5, 6), jdbc.queryForList(
            "SELECT status_id FROM menu_item_order ORDER BY id", Integer.class
        ));
        Assertions.assertEquals(0, jdbc.queryForObject("""
            SELECT count(*) FROM personage_available_badge p JOIN badge b ON b.id = p.badge_id WHERE b.code = 'sixth-season'
            """, Integer.class));
        Assertions.assertEquals(0, jdbc.queryForObject("""
            SELECT count(*) FROM pgroup_to_badge p JOIN badge b ON b.id = p.badge_id WHERE b.code = 'sixth-season'
            """, Integer.class));
    }

    private void seedSeasonSix() {
        jdbc.execute("""
            INSERT INTO badge (id, code, locale) VALUES (10001, 'wipe-preserved', '{}');
            INSERT INTO pgroup (
                id, is_active, init_date, next_event_date, next_rumor_date, event_intervals_setting,
                time_zone_setting, name, active_badge_id, raid_level, effective_tax, last_tax_update
            ) SELECT id, true, NOW(), NOW(), NOW(), '{}', '+03:00', 'Wipe group ' || id, 10001, 25, 99, NOW()
              FROM generate_series(301, 303) AS id;
            INSERT INTO personage (
                id, name, money, last_energy_change, energy, effects, storm_shards, member_pgroup_id,
                energy_recovery_notification_time, battle_position, targeting_tactic, online_streak
            ) SELECT id, 'Wipe seeker ' || id, 12345, NOW() - INTERVAL '1 day', 12,
                '{"effects":{"old":{"marker":true}}}', 54, 301, NOW() + INTERVAL '2 hours', 'BACK', 'THREAT', 50
              FROM generate_series(201, 202) AS id;
            INSERT INTO usertg (id, is_active_private_messages, language_id, init_date, personage_id, username)
                VALUES (10001, true, 1, NOW(), 201, 'wipe_test');
            INSERT INTO usertg_referer VALUES (10001, 'wipe-test-source', NOW());
            INSERT INTO usertg_state VALUES (10001, '{"old_state":true}');
            INSERT INTO pgroup_to_personage (pgroup_id, personage_id, is_active, online_streak)
                VALUES (301, 201, true, 50), (301, 202, true, 25);
            INSERT INTO personage_available_badge VALUES (201, 10001, true);
            INSERT INTO pgroup_to_badge VALUES (301, 10001);
            INSERT INTO season_personage_stats (season_number, personage_id, quests_success, quests_total)
                VALUES (6, 201, 30, 40);
            INSERT INTO season_pgroup_stats (season_number, pgroup_id, raids_success, raids_total, raid_points)
                VALUES (6, 301, 25, 35, 40);
            INSERT INTO season_pgroup_personage_stats (
                season_number, pgroup_id, personage_id, raids_success, raids_total, outpost_building_materials
            ) VALUES (6, 301, 201, 20, 25, 500);
            INSERT INTO season_pgroup_outpost_build_contribution VALUES (6, 301, 2, 4, 201, 500), (5, 303, 1, 1, 202, 25);
            INSERT INTO pgroup_outpost VALUES
                (301, 1, 5, '{"materials":50}'), (301, 2, 3, NULL),
                (302, 1, 1, '{"materials":20}'), (303, 1, 0, '{"materials":25}');
            INSERT INTO pgroup_outpost_building_contribution VALUES
                (301, 1, 201, 50), (301, 2, 201, 75), (302, 1, 202, 20), (303, 1, 202, 25);
            INSERT INTO group_leaved_members (pgroup_id, personage_id) VALUES (301, 201);
            INSERT INTO anomaly_rating VALUES (301, 1520), (302, 740);
            INSERT INTO item_object (
                id, code, health, crit_chance, dodge_chance, crit_multiplier, speed, base_threat,
                attack_type, attack_range, attack, locale, personage_slot_ids
            ) VALUES (10001, 'sword', 10, 0, 0, 1.5, 10, 1, 'SLASH', 1, 70, '{}', ARRAY[1]);
            INSERT INTO item (item_object_id, rarity, personage_id, is_equipped, enhance_level)
                VALUES (10001, 1, 201, true, 6), (10001, 2, 201, false, 3), (10001, 1, NULL, false, 0);
            INSERT INTO personage_equipment_loadout (
                personage_id, name, item_ids, default_event_type_ids, battle_position, targeting_tactic
            ) VALUES (201, 'Old default', ARRAY(SELECT id FROM item WHERE personage_id = 201), ARRAY[1, 3], 'BACK', 'THREAT'),
                (202, 'Empty default', ARRAY[]::bigint[], ARRAY[2], 'FRONT', 'THREAT');
            INSERT INTO personage_random (personage_id, raid_item_random_pool) VALUES (201, '{"old":1}');
            INSERT INTO everyday_spin (pgroup_id, personage_id, choose_date) VALUES (301, 201, CURRENT_DATE);
            INSERT INTO event (id, type_id, is_enabled, code) VALUES
                (10001, 1, true, 'wipe-raid'), (10002, 3, true, 'dragon'),
                (10003, 4, true, 'wipe-duel'), (10004, 2, true, 'wipe-quest'), (10005, 5, true, 'wipe-anomaly');
            INSERT INTO launched_event (id, event_id, start_date, end_date, status_id, event_params) VALUES
                (10001, 10001, NOW() - INTERVAL '2 days', NOW() - INTERVAL '1 day', 3, '{"raidLevel":25}'),
                (10002, 10001, NOW() - INTERVAL '2 days', NOW() - INTERVAL '1 day', 2, '{}'),
                (10003, 10004, NOW(), NOW() + INTERVAL '1 hour', 0, '{}'),
                (10004, 10002, NOW(), NOW() + INTERVAL '1 hour', 0, '{}'),
                (10005, 10005, NOW(), NOW() + INTERVAL '1 hour', 0, '{}'),
                (10006, 10005, NOW(), NOW() + INTERVAL '1 hour', 0, '{}'),
                (10007, 10003, NOW() - INTERVAL '2 days', NOW() - INTERVAL '1 day', 3, '{}'),
                (10009, 10002, NOW() - INTERVAL '2 days', NOW() - INTERVAL '1 day', 3, '{}');
            INSERT INTO personage_to_event (personage_id, launched_event_id, personage_params)
                VALUES (201, 10001, '{"old_snapshot":true}'), (201, 10003, '{}'),
                       (201, 10004, '{"world_participant":true}'), (202, 10007, '{}');
            INSERT INTO launched_event_to_pgroup VALUES (301, 10001), (301, 10004), (301, 10005), (302, 10006);
            INSERT INTO personage_raid_result (personage_id, launched_event_id, stats, reward, generated_item_id, storm_shards)
                SELECT 201, 10001, '{"damage":500}', 321, min(id), 8 FROM item;
            INSERT INTO personage_raid_result (personage_id, launched_event_id, stats, reward) VALUES (202, 10002, '{}', 0);
            INSERT INTO pgroup_battle_result VALUES (301, 10001, '{"old_result":true}');
            INSERT INTO event_battle_log VALUES (10001, '{"old_init":true}', '{"old_log":true}');
            INSERT INTO duel VALUES (201, 202, 201, 10007);
            INSERT INTO anomaly (launched_event_id, pgroup_id, owner_personage_id, phase, mode, pve_template_code)
                VALUES (10005, 301, 201, 'ACCEPTED', 'DANGEROUS', 'old-template'),
                       (10006, 302, 202, 'ACCEPTED', 'DANGEROUS', 'old-template');
            UPDATE anomaly SET opponent_launched_event_id = 10006 WHERE launched_event_id = 10005;
            UPDATE anomaly SET opponent_launched_event_id = 10005 WHERE launched_event_id = 10006;
            INSERT INTO world_raid_template VALUES (10002, '{}', '{}');
            INSERT INTO world_raid_launched (
                id, event_id, start_date, end_date, status_id, info, contribution, required_contribution, fund, launched_event_id
            ) VALUES (10001, 10002, NOW(), NULL, 2, '{}', 900, 1000, 8000, 10004),
                     (10002, 10002, NOW(), NULL, 1, '{}', 100, 1000, 4000, NULL),
                     (10003, 10002, NOW() - INTERVAL '2 days', NOW() - INTERVAL '1 day', 3, '{}', 1000, 1000, 6000, 10009);
            INSERT INTO world_raid_research VALUES (10001, 201, 100, NULL), (10002, 202, 50, NULL), (10003, 201, 500, 300);
            INSERT INTO world_raid_launched_pgroup VALUES (10001, 301, NOW());
            INSERT INTO world_raid_launched_tg VALUES (10002, 999, 1, 123);
            INSERT INTO contraband_chest (id, tier, finder_personage_id, status, created_at, expires_at, processed_at)
                SELECT id, 1, 201, id, NOW() - INTERVAL '1 day', NOW() + INTERVAL '1 day',
                    CASE WHEN id >= 4 THEN NOW() - INTERVAL '1 hour' ELSE NULL END FROM generate_series(1, 6) AS id;
            INSERT INTO menu_item (id, is_available, category_id, code) VALUES (10001, true, 1, 'wipe-food');
            INSERT INTO menu_item_order (
                id, menu_item_id, ordering_personage_id, accepting_personage_id, expire_date_time, status_id, pgroup_id
            ) SELECT id, 10001, 201, 202, NOW() + INTERVAL '1 hour', id, 301 FROM generate_series(1, 6) AS id;
            """);
    }

    private Map<String, String> preservedSnapshot() {
        final var result = new LinkedHashMap<String, String>();
        for (final var table : PRESERVED_TABLES) {
            result.put(table, tableSnapshot(table));
        }
        result.put("raid_results_without_item_links", querySnapshot("""
            SELECT to_jsonb(r) - 'generated_item_id' AS value FROM personage_raid_result r
            """));
        result.put("world_fields_except_refreshed_opponent", querySnapshot("""
            SELECT to_jsonb(w) - CASE WHEN status_id IN (1, 2) THEN 'info' ELSE '' END AS value FROM world_raid_launched w
            """));
        result.put("active_world_battle_event", querySnapshot("SELECT to_jsonb(e) AS value FROM launched_event e WHERE id = 10004"));
        return result;
    }

    private String productionDragonInfo() throws Exception {
        final var mapper = TomlMapper.builder().addModule(new JavaTimeModule()).addModule(new Jdk8Module()).build();
        try (final var stream = getClass().getClassLoader().getResourceAsStream("game-data/prod/world_raids_v4.toml")) {
            final var template = mapper.readValue(stream, WorldRaids.class).raid().stream()
                .filter(raid -> raid.code().equals("dragon"))
                .findFirst().orElseThrow();
            return new JsonUtils().mapToPostgresJson(new WorldRaidBattleGenerator().launchedFromTemplate(template.info())).getValue();
        }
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

    private void migrate(boolean beforeWipe) throws Exception {
        try (Connection connection = source.getConnection()) {
            final var database = DatabaseFactory.getInstance().findCorrectDatabaseImplementation(new JdbcConnection(connection));
            database.setDefaultSchemaName(schema);
            try (final var accessor = new ClassLoaderResourceAccessor();
                 final var liquibase = new Liquibase("migrations/main-changelog.xml", accessor, database)) {
                final var boundary = beforeWipe ? WIPE_FILE : BADGE_AWARD_FILE;
                Assertions.assertTrue(liquibase.getDatabaseChangeLog().getChangeSets().stream()
                    .anyMatch(change -> change.getFilePath().endsWith(boundary)));
                final int count = (int) liquibase.listUnrunChangeSets(new Contexts(), new LabelExpression()).stream()
                    .takeWhile(change -> !change.getFilePath().endsWith(boundary))
                    .count();
                if (count > 0) {
                    liquibase.update(count, new Contexts(), new LabelExpression());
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
