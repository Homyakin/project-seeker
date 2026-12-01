package ru.homyakin.seeker.game.item;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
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
import org.mockito.Mockito;
import org.postgresql.ds.PGSimpleDataSource;
import org.springframework.jdbc.core.JdbcTemplate;
import ru.homyakin.seeker.game.item.catalog.EquipmentCatalogLoader;
import ru.homyakin.seeker.game.item.catalog.ItemObjectsToml;
import ru.homyakin.seeker.game.item.catalog.LoadedEquipmentCatalog;
import ru.homyakin.seeker.game.item.database.ItemModifierDao;
import ru.homyakin.seeker.game.item.database.ItemObjectDao;
import ru.homyakin.seeker.game.item.models.ModifierType;
import ru.homyakin.seeker.game.item.models.Modifier;
import ru.homyakin.seeker.game.personage.models.PersonageSlot;
import ru.homyakin.seeker.utils.JsonUtils;

/** Ordinary startup exposes the complete catalog and preserves new-season equipment on restart. */
@EnabledIfEnvironmentVariable(named = "SEEKER_POSTGRES_TEST_URL", matches = ".+")
class ItemCatalogPostgresIntegrationTest {
    private PGSimpleDataSource admin;
    private PGSimpleDataSource source;
    private JdbcTemplate jdbc;
    private String schema;

    @BeforeEach
    void setUp() throws Exception {
        schema = "item_catalog_" + UUID.randomUUID().toString().replace("-", "");
        admin = dataSource();
        new JdbcTemplate(admin).execute("CREATE SCHEMA " + schema);
        source = dataSource();
        source.setCurrentSchema(schema);
        jdbc = new JdbcTemplate(source);
        try (Connection connection = source.getConnection()) {
            final var database = DatabaseFactory.getInstance()
                .findCorrectDatabaseImplementation(new JdbcConnection(connection));
            database.setDefaultSchemaName(schema);
            try (final var liquibase = new Liquibase(
                "migrations/main-changelog.xml", new ClassLoaderResourceAccessor(), database
            )) {
                liquibase.update(new Contexts(), new LabelExpression());
            }
        }
    }

    @AfterEach
    void tearDown() {
        if (admin != null && schema != null) {
            new JdbcTemplate(admin).execute("DROP SCHEMA IF EXISTS " + schema + " CASCADE");
        }
    }

    @Test
    void ordinaryLoadMakesAllCurrentObjectsAndModifiersAvailableAndRestartPreservesEquipment() {
        final var json = new JsonUtils();
        final var objects = new ItemObjectDao(source, json);
        final var modifiers = new ItemModifierDao(source, json);
        final var service = new ItemCatalogService(objects, modifiers);
        final var expected = EquipmentCatalogLoader.load();

        Assertions.assertEquals(expected, service.load());
        Assertions.assertEquals(expected.itemObjects().size(), jdbc.queryForObject("SELECT count(*) FROM item_object", Integer.class));
        Assertions.assertEquals(expected.modifiers().size(), jdbc.queryForObject("SELECT count(*) FROM item_modifier", Integer.class));
        for (final var object : expected.itemObjects()) {
            final int id = jdbc.queryForObject("SELECT id FROM item_object WHERE code = ?", Integer.class, object.code());
            Assertions.assertEquals(object, objects.getById(id).orElseThrow().object());
            Assertions.assertEquals(object, objects.getByIdForShare(id).orElseThrow().object());
        }
        for (final var modifier : expected.modifiers()) {
            final int id = jdbc.queryForObject("SELECT id FROM item_modifier WHERE code = ?", Integer.class, modifier.code());
            Assertions.assertEquals(modifier, modifiers.getById(id).orElseThrow().modifier());
        }
        for (final var slot : PersonageSlot.values()) {
            final var expectedCodes = expected.itemObjects().stream()
                .filter(object -> object.slots().contains(slot))
                .map(object -> object.code())
                .collect(Collectors.toSet());
            Assertions.assertEquals(expectedCodes, objects.listBySlot(slot).stream()
                .map(object -> object.object().code()).collect(Collectors.toSet()));
            if (!expectedCodes.isEmpty()) {
                Assertions.assertTrue(expectedCodes.contains(objects.getRandomObject(slot).object().code()));
            }
            final var expectedModifiers = expected.modifiers().stream()
                .filter(modifier -> modifier.availableOnSlots().contains(slot)).toList();
            if (!expectedModifiers.isEmpty()) {
                Assertions.assertTrue(expectedModifiers.contains(
                    modifiers.getRandomModifier(slot, Set.of(ModifierType.values())).modifier()));
            }
        }

        jdbc.update("""
            INSERT INTO personage (id, name, money, last_energy_change, energy, effects)
            VALUES (9001, 'Catalog restart', 300, NOW(), 100, '{"effects":{}}')
            """);
        jdbc.update("""
            INSERT INTO item (item_object_id, rarity, personage_id, is_equipped, enhance_level)
            SELECT id, 2, 9001, true, 6 FROM item_object WHERE code = 'sword'
            """);
        final var definitions = List.of(snapshot("item_object"), snapshot("item_modifier"));
        final var equipment = snapshot("item");
        final var people = snapshot("personage");

        service.load();

        Assertions.assertEquals(definitions, List.of(snapshot("item_object"), snapshot("item_modifier")));
        Assertions.assertEquals(equipment, snapshot("item"));
        Assertions.assertEquals(people, snapshot("personage"));
        Assertions.assertEquals(0, jdbc.queryForObject("""
            SELECT count(*) FROM information_schema.columns WHERE table_schema = current_schema() AND (
                (table_name = 'item_object' AND column_name IN (
                    'acquisition_enabled', 'progression_version', 'attack_type', 'attack_range', 'attack'
                )) OR (table_name = 'item_modifier' AND column_name = 'assignment_enabled')
                    OR (table_name = 'item' AND column_name = 'enhance_revision')
            )
            """, Integer.class));
        for (final var table : List.of(
            "item_catalog_release", "item_object_catalog_lifecycle_backup", "item_modifier_catalog_lifecycle_backup"
        )) {
            Assertions.assertNull(jdbc.queryForObject("SELECT to_regclass(?)", String.class, schema + "." + table));
        }
    }

    private String snapshot(String table) {
        return jdbc.queryForObject(
            "SELECT COALESCE(jsonb_agg(to_jsonb(row) ORDER BY to_jsonb(row)::text), '[]'::jsonb)::text FROM " + table + " row",
            String.class
        );
    }

    @Test
    void ordinaryServiceAcceptsAdditionalObjectsAndModifiersWithoutChangingTheLoaderOrWhitelist() {
        final var current = EquipmentCatalogLoader.load();
        final var additionalItem = ItemObjectsToml.load(new ByteArrayInputStream("""
            [[item]]
            code = "additional_jacket"
            slots = ["BODY"]
            health = 77
            critChance = 0
            dodgeChance = 0
            critMultiplier = 0
            speed = 1
            baseThreat = 2
            impact = 0

            [item.locales.RU]
            text = "Дополнительная куртка"
            form = "FEMININE"
            """.getBytes(StandardCharsets.UTF_8))).itemObjects().getFirst();
        final var basis = current.modifiers().getFirst();
        final var additionalModifier = new Modifier(
            "additional_modifier", basis.activeEnum(), basis.type(), basis.availableOnSlots(), basis.locales()
        );
        final var itemObjects = new ArrayList<>(current.itemObjects());
        itemObjects.add(additionalItem);
        final var itemModifiers = new ArrayList<>(current.modifiers());
        itemModifiers.add(additionalModifier);
        final var extended = new LoadedEquipmentCatalog(itemObjects, itemModifiers, current.defaultItems());
        final var json = new JsonUtils();
        final var objects = new ItemObjectDao(source, json);
        final var modifiers = new ItemModifierDao(source, json);
        final var service = new ItemCatalogService(objects, modifiers);

        try (final var loader = Mockito.mockStatic(EquipmentCatalogLoader.class)) {
            loader.when(EquipmentCatalogLoader::load).thenReturn(extended);
            service.load();
        }

        Assertions.assertEquals(current.itemObjects().size() + 1,
            jdbc.queryForObject("SELECT count(*) FROM item_object", Integer.class));
        Assertions.assertEquals(current.modifiers().size() + 1,
            jdbc.queryForObject("SELECT count(*) FROM item_modifier", Integer.class));
        final int objectId = jdbc.queryForObject("SELECT id FROM item_object WHERE code = ?", Integer.class, additionalItem.code());
        final int modifierId = jdbc.queryForObject("SELECT id FROM item_modifier WHERE code = ?", Integer.class, additionalModifier.code());
        Assertions.assertEquals(additionalItem, objects.getByIdForShare(objectId).orElseThrow().object());
        Assertions.assertTrue(objects.listBySlot(PersonageSlot.BODY).stream().anyMatch(value -> value.id() == objectId));
        Assertions.assertEquals(additionalModifier, modifiers.getById(modifierId).orElseThrow().modifier());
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
