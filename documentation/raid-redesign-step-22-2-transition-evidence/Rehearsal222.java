import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.PosixFilePermissions;
import java.security.MessageDigest;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import javax.sql.DataSource;
import liquibase.Contexts;
import liquibase.LabelExpression;
import liquibase.Liquibase;
import liquibase.database.DatabaseFactory;
import liquibase.database.jvm.JdbcConnection;
import liquibase.resource.ClassLoaderResourceAccessor;
import org.postgresql.ds.PGSimpleDataSource;
import org.springframework.aop.support.AopUtils;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.core.env.MapPropertySource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.EnableTransactionManagement;
import ru.homyakin.seeker.game.battle.PlayerCombatConfig;
import ru.homyakin.seeker.game.item.ItemCatalogService;
import ru.homyakin.seeker.game.item.catalog.EquipmentCatalogVersion;
import ru.homyakin.seeker.game.item.catalog.EquipmentReleaseConfig;
import ru.homyakin.seeker.game.item.catalog.EquipmentReleaseCoordinator;
import ru.homyakin.seeker.game.item.catalog.ItemModifiersToml;
import ru.homyakin.seeker.game.item.catalog.ItemObjectsToml;
import ru.homyakin.seeker.game.item.database.ItemCatalogLifecycleDao;
import ru.homyakin.seeker.game.item.database.ItemDao;
import ru.homyakin.seeker.game.item.database.ItemModifierDao;
import ru.homyakin.seeker.game.item.database.ItemObjectDao;
import ru.homyakin.seeker.game.personage.power.PowerDisplayService;
import ru.homyakin.seeker.utils.JsonUtils;

/**
 * Disposable operator helper, not game code. Never starts Boot, InitGameData, Telegram or schedulers.
 * Arguments: snapshot|migrate|stage|activate|repeat, absolute NEW summary JSON path in PRIVATE_DIRECTORY.
 * Required env: REHEARSAL_JDBC_URL, REHEARSAL_JDBC_USER, REHEARSAL_JDBC_PASSWORD.
 * Uses only the restored public schema; all catalog writes go through existing Liquibase/coordinator.
 * No SQL writes, synthetic inventories, manual ACTIVE transitions or backup rewriting are implemented.
 */
public final class Rehearsal222 {
    private static final Path PRIVATE_DIRECTORY = Path.of("/tmp/.private/user/seeker-rehearsal-222.9Vt1qi");
    private static final String DATABASE = "seeker_rehearsal_222";
    private static final String RELEASE = "homyakin.seeker.equipment-release.";
    private static final String COMBAT = "homyakin.seeker.player-combat.";
    private static final String DISPLAY = "homyakin.seeker.power-display.version";
    private static final Set<String> MUTABLE_TABLES = Set.of(
        "databasechangelog", "databasechangeloglock", "item", "item_object", "item_modifier",
        "item_catalog_release", "item_object_catalog_lifecycle_backup", "item_modifier_catalog_lifecycle_backup"
    );

    public static void main(String[] args) throws Exception {
        // Suppress framework messages as exception diagnostics may contain database values.
        System.setOut(new PrintStream(OutputStream.nullOutputStream()));
        System.setErr(new PrintStream(OutputStream.nullOutputStream()));
        if (args.length != 2 || !Set.of("snapshot", "migrate", "stage", "activate", "repeat").contains(args[0])) {
            System.exit(2);
        }
        final var output = Path.of(args[1]).toAbsolutePath().normalize();
        if (!PRIVATE_DIRECTORY.equals(output.getParent())) {
            System.exit(2);
        }
        final var summary = new LinkedHashMap<String, Object>();
        summary.put("mode", args[0]);
        summary.put("scope", "isolated restored public schema, existing application mechanisms only");
        summary.put("fingerprintMethod", "SHA-256 of sorted PostgreSQL SHA-256 canonical-JSON row hashes plus row count");
        int exit = 0;
        // Reserve a new private output before touching the database; never overwrite prior evidence.
        try (final var writer = Files.newBufferedWriter(output, StandardCharsets.UTF_8,
            StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE)) {
            Files.setPosixFilePermissions(output, PosixFilePermissions.fromString("rw-------"));
            try {
                run(args[0], summary);
                summary.put("outcome", "PASS");
            } catch (Throwable failure) {
                summary.put("outcome", "FAIL");
                final var classes = new ArrayList<String>();
                String sqlState = null;
                for (var cause = failure; cause != null; cause = cause.getCause()) {
                    classes.add(cause.getClass().getName());
                    if (cause instanceof CheckFailure check) {
                        summary.put("failedCheck", check.getMessage());
                    }
                    if (cause instanceof SQLException sql) {
                        sqlState = sql.getSQLState();
                    }
                }
                summary.put("failureClasses", classes);
                if (sqlState != null) {
                    summary.put("sqlState", sqlState);
                }
                // No exception messages/stack traces: they may contain rows, SQL parameters or secrets.
                exit = 1;
            }
            new ObjectMapper().enable(SerializationFeature.INDENT_OUTPUT).writeValue(writer, summary);
        }
        System.exit(exit);
    }

    private static void run(String mode, Map<String, Object> summary) throws Exception {
        final var source = source(mode);
        final var expectedDatabase = source.getDatabaseName();
        try (final var connection = source.getConnection()) {
            try (final var rows = connection.createStatement().executeQuery(
                "SELECT current_database(), current_user, current_schema(), current_setting('server_version_num')")) {
                rows.next();
                require(expectedDatabase.equals(rows.getString(1)), "targetDatabase");
                require("rehearsal222".equals(rows.getString(2)), "targetRole");
                require("public".equals(rows.getString(3)), "targetSchema");
                require(rows.getInt(4) / 10000 == 18, "targetPostgresMajor");
            }
        }
        summary.put("targetVerified", true);
        final var before = snapshot(source);
        if (mode.equals("snapshot")) {
            summary.put("copyKind", expectedDatabase.equals(DATABASE) ? "transition" : "return");
            summary.put("snapshot", before);
            return;
        }
        summary.put("before", before);
        if (mode.equals("migrate")) {
            require(((Number) before.get("migrationCount")).longValue() == 122, "expected122Migrations");
            migrate(source);
        } else if (mode.equals("repeat")) {
            require("ACTIVE".equals(before.get("releaseStatus")), "repeatRequiresActive");
            prepare(source, false, summary);
            final var afterFalse = snapshot(source);
            summary.put("afterActivateFalse", afterFalse);
            require(before.equals(afterFalse), "activeRestartFalseIdempotent");
            prepare(source, true, summary);
        } else {
            require(((Number) before.get("migrationCount")).longValue() == 124, "expected124Migrations");
            prepare(source, mode.equals("activate"), summary);
        }
        final var after = snapshot(source);
        summary.put("after", after);
        checkPreserved(before, after);
        summary.put("protectedStatePreserved", true);
        if (mode.equals("migrate")) {
            require(((Number) after.get("migrationCount")).longValue() == 124, "migrationCount124");
        } else if (mode.equals("repeat")) {
            require(before.equals(after), "activeRestartTrueIdempotent");
            summary.put("freshContextsBothActivationFlagsIdempotent", true);
        } else {
            require((mode.equals("activate") ? "ACTIVE" : "STAGED").equals(after.get("releaseStatus")),
                "expectedReleaseStatus");
            final var beforeTables = map(before.get("tables"));
            final var afterTables = map(after.get("tables"));
            for (final var table : List.of("item_object_catalog_lifecycle_backup", "item_modifier_catalog_lifecycle_backup")) {
                require(beforeTables.get(table).equals(afterTables.get(table)), "rollbackBaselinePreserved");
            }
            summary.put("rollbackBaselinePreserved", true);
        }
    }

    private static PGSimpleDataSource source(String mode) {
        final var url = environment("REHEARSAL_JDBC_URL");
        require(url.equals("jdbc:postgresql://127.0.0.1:5432/" + DATABASE)
            || (mode.equals("snapshot") && url.equals("jdbc:postgresql://127.0.0.1:5432/" + DATABASE + "_return")),
            "isolatedLoopbackUrl");
        final var source = new PGSimpleDataSource();
        source.setUrl(url);
        source.setUser(environment("REHEARSAL_JDBC_USER"));
        source.setPassword(environment("REHEARSAL_JDBC_PASSWORD"));
        source.setCurrentSchema("public");
        return source;
    }

    private static String environment(String name) {
        final var value = System.getenv(name);
        if (value == null || value.isBlank()) {
            throw new IllegalStateException("Required environment setting absent");
        }
        return value;
    }

    private static void migrate(DataSource source) throws Exception {
        try (final var connection = source.getConnection()) {
            final var database = DatabaseFactory.getInstance().findCorrectDatabaseImplementation(new JdbcConnection(connection));
            database.setDefaultSchemaName("public");
            try (final var liquibase = new Liquibase(
                "migrations/main-changelog.xml", new ClassLoaderResourceAccessor(), database)) {
                liquibase.update(new Contexts(), new LabelExpression());
            }
        }
    }

    private static void prepare(DataSource source, boolean activate, Map<String, Object> summary) throws Exception {
        final var objects = load("game-data/item_objects_catalog.toml", ItemObjectsToml::load);
        final var modifiers = load("game-data/item_modifiers_catalog.toml", ItemModifiersToml::load);
        final var settings = new LinkedHashMap<String, Object>();
        settings.put(RELEASE + "catalog-version", "SCALING_V5");
        settings.put(RELEASE + "activate-on-startup", activate);
        settings.put(COMBAT + "version", "SCALING_SKILLS_V3");
        settings.put(COMBAT + "tempo-version", "ACCELERATED_V1");
        settings.put(DISPLAY, "REFERENCE_V1");
        summary.put("selectedRuntime", settings);
        try (final var context = new AnnotationConfigApplicationContext()) {
            context.getEnvironment().getPropertySources().addFirst(new MapPropertySource("isolated-rehearsal", settings));
            context.registerBean(DataSource.class, () -> source);
            context.register(RuntimeConfiguration.class);
            context.refresh();
            final var coordinator = context.getBean(EquipmentReleaseCoordinator.class);
            require(AopUtils.isAopProxy(coordinator), "transactionalCoordinatorProxy");
            require(context.getBean(PlayerCombatConfig.class).version().name().equals("SCALING_SKILLS_V3"), "boundSkills");
            require(context.getBean(PlayerCombatConfig.class).tempoVersion().name().equals("ACCELERATED_V1"), "boundTempo");
            require(context.getBean(PowerDisplayService.class).version().name().equals("REFERENCE_V1"), "boundDisplay");
            coordinator.prepare(objects.itemObjects(), modifiers.modifiers());
            summary.put("transactionalCoordinatorProxy", true);
            final var catalog = coordinator.selectedCatalog();
            require(catalog.release().catalogVersion() == EquipmentCatalogVersion.SCALING_V5, "selectedV5");
            final var jdbc = new JdbcTemplate(source);
            final var objectDao = context.getBean(ItemObjectDao.class);
            for (final var item : catalog.itemObjects()) {
                final var id = jdbc.queryForObject("SELECT id FROM item_object WHERE code = ?", Integer.class, item.code());
                require(item.equals(objectDao.getById(id).orElseThrow().object()), "storedV5Object");
            }
            final var modifierDao = context.getBean(ItemModifierDao.class);
            for (final var modifier : catalog.modifiers()) {
                final var id = jdbc.queryForObject("SELECT id FROM item_modifier WHERE code = ?", Integer.class, modifier.code());
                require(modifier.equals(modifierDao.getById(id).orElseThrow().modifier()), "storedV5Modifier");
            }
            require(jdbc.queryForObject("SELECT count(*) FROM item_object WHERE acquisition_enabled", Integer.class)
                == (activate ? catalog.itemObjects().size() : (jdbc.queryForObject(
                    "SELECT count(*) FROM item_catalog_release WHERE code='SCALING_V5' AND status='ACTIVE'", Integer.class) == 1
                        ? catalog.itemObjects().size() : objects.itemObjects().size())), "objectAvailability");
            require(jdbc.queryForObject("SELECT count(*) FROM item_modifier WHERE assignment_enabled", Integer.class)
                == (activate ? catalog.modifiers().size() : (jdbc.queryForObject(
                    "SELECT count(*) FROM item_catalog_release WHERE code='SCALING_V5' AND status='ACTIVE'", Integer.class) == 1
                        ? catalog.modifiers().size() : modifiers.modifiers().size())), "modifierAvailability");
            summary.put("storedV5CatalogMatchesValidatedResources", true);
        }
    }

    private static Map<String, Object> snapshot(DataSource source) throws Exception {
        final var result = new LinkedHashMap<String, Object>();
        try (final var connection = source.getConnection()) {
            connection.setReadOnly(true);
            connection.setTransactionIsolation(Connection.TRANSACTION_REPEATABLE_READ);
            connection.setAutoCommit(false);
            final var tables = new LinkedHashMap<String, Object>();
            final var names = new ArrayList<String>();
            try (final var rows = connection.createStatement().executeQuery(
                "SELECT table_name FROM information_schema.tables WHERE table_schema='public' AND table_type='BASE TABLE' ORDER BY table_name")) {
                while (rows.next()) {
                    names.add(rows.getString(1));
                }
            }
            for (final var name : names) {
                tables.put(name, fingerprint(connection, "SELECT * FROM public." + quoted(name)));
            }
            result.put("tables", tables);
            result.put("tableCount", names.size());
            result.put("migrationCount", scalar(connection, "SELECT count(*) FROM databasechangelog"));
            final var protectedState = new LinkedHashMap<String, Object>();
            protectedState.put("itemIdentityRarityOwnershipEquipmentEnhanceLevel", fingerprint(connection,
                "SELECT id,item_object_id,item_modifier_id,rarity,personage_id,is_equipped,enhance_level FROM item"));
            protectedState.put("itemRarity", fingerprint(connection, "SELECT id,rarity FROM item"));
            protectedState.put("itemEnhanceLevel", fingerprint(connection, "SELECT id,enhance_level FROM item"));
            protectedState.put("itemOwners", fingerprint(connection, "SELECT id,personage_id FROM item"));
            protectedState.put("equippedItems", fingerprint(connection, "SELECT id,personage_id,is_equipped FROM item"));
            protectedState.put("loadouts", tables.get("personage_equipment_loadout"));
            protectedState.put("groups", tables.get("pgroup"));
            protectedState.put("groupMemberships", tables.get("pgroup_to_personage"));
            protectedState.put("groupRaidLevels", fingerprint(connection, "SELECT id,raid_level FROM pgroup"));
            protectedState.put("events", tables.get("launched_event"));
            protectedState.put("currencies", fingerprint(connection, "SELECT id,money,storm_shards FROM personage"));
            protectedState.put("moneyTotal", scalar(connection, "SELECT coalesce(sum(money),0) FROM personage"));
            protectedState.put("stormShardsTotal", scalar(connection, "SELECT coalesce(sum(storm_shards),0) FROM personage"));
            result.put("protectedState", protectedState);
            result.put("ownedItems", scalar(connection, "SELECT count(*) FROM item WHERE personage_id IS NOT NULL"));
            result.put("equippedItems", scalar(connection, "SELECT count(*) FROM item WHERE is_equipped"));
            final boolean revisionExists = scalar(connection,
                "SELECT count(*) FROM information_schema.columns WHERE table_schema='public' AND table_name='item' AND column_name='enhance_revision'") == 1;
            final var revision = new LinkedHashMap<String, Object>();
            revision.put("columnExists", revisionExists);
            revision.put("fingerprint", fingerprint(connection,
                "SELECT id," + (revisionExists ? "enhance_revision" : "0::bigint AS enhance_revision") + " FROM item"));
            if (revisionExists) {
                revision.put("total", scalar(connection, "SELECT coalesce(sum(enhance_revision),0) FROM item"));
                revision.put("minimum", scalar(connection, "SELECT coalesce(min(enhance_revision),0) FROM item"));
                revision.put("maximum", scalar(connection, "SELECT coalesce(max(enhance_revision),0) FROM item"));
            } else {
                revision.put("total", 0L);
                revision.put("minimum", 0L);
                revision.put("maximum", 0L);
            }
            result.put("enhanceRevision", revision);
            if (names.contains("item_catalog_release")) {
                try (final var rows = connection.createStatement().executeQuery(
                    "SELECT status FROM item_catalog_release WHERE code='SCALING_V5'")) {
                    result.put("releaseStatus", rows.next() ? rows.getString(1) : "ABSENT");
                }
                result.put("availableObjects", scalar(connection, "SELECT count(*) FROM item_object WHERE acquisition_enabled"));
                result.put("availableModifiers", scalar(connection, "SELECT count(*) FROM item_modifier WHERE assignment_enabled"));
            } else {
                result.put("releaseStatus", "TABLE_ABSENT");
            }
            connection.rollback();
        }
        return result;
    }

    private static Map<String, Object> fingerprint(Connection connection, String projection) throws Exception {
        final var hash = MessageDigest.getInstance("SHA-256");
        long count = 0;
        try (final var statement = connection.createStatement()) {
            statement.setFetchSize(1000);
            try (final var rows = statement.executeQuery(
                "SELECT encode(sha256(convert_to(to_jsonb(r)::text,'UTF8')),'hex') FROM (" + projection + ") r ORDER BY 1")) {
                while (rows.next()) {
                    hash.update(rows.getString(1).getBytes(StandardCharsets.US_ASCII));
                    hash.update((byte) '\n');
                    ++count;
                }
            }
        }
        hash.update(Long.toString(count).getBytes(StandardCharsets.US_ASCII));
        return Map.of("count", count, "sha256", HexFormat.of().formatHex(hash.digest()));
    }

    private static long scalar(Connection connection, String sql) throws SQLException {
        try (final var statement = connection.createStatement(); final var rows = statement.executeQuery(sql)) {
            rows.next();
            return rows.getLong(1);
        }
    }

    private static void checkPreserved(Map<String, Object> before, Map<String, Object> after) {
        require(before.get("protectedState").equals(after.get("protectedState")), "protectedStateUnchanged");
        final var afterTables = map(after.get("tables"));
        for (final var table : map(before.get("tables")).entrySet()) {
            if (!MUTABLE_TABLES.contains(table.getKey())) {
                require(table.getValue().equals(afterTables.get(table.getKey())), "unrelatedTableUnchanged");
            }
        }
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> map(Object value) {
        return (Map<String, Object>) value;
    }

    private static String quoted(String name) {
        return '"' + name.replace("\"", "\"\"") + '"';
    }

    private static void require(boolean condition, String check) {
        if (!condition) {
            // Only fixed nonpersonal check identifiers are used here.
            throw new CheckFailure(check);
        }
    }

    private static <T> T load(String path, Function<InputStream, T> loader) throws Exception {
        try (final var input = Rehearsal222.class.getClassLoader().getResourceAsStream(path)) {
            require(input != null, "catalogResourcePresent");
            return loader.apply(input);
        }
    }

    private static final class CheckFailure extends IllegalStateException {
        private CheckFailure(String check) {
            super(check);
        }
    }

    @Configuration(proxyBeanMethods = false)
    @EnableTransactionManagement(proxyTargetClass = true)
    @EnableConfigurationProperties({EquipmentReleaseConfig.class, PlayerCombatConfig.class})
    @Import({ItemObjectDao.class, ItemModifierDao.class, ItemCatalogLifecycleDao.class,
        ItemCatalogService.class, ItemDao.class, EquipmentReleaseCoordinator.class, PowerDisplayService.class})
    static class RuntimeConfiguration {
        @Bean
        JsonUtils jsonUtils() {
            return new JsonUtils();
        }

        @Bean
        PlatformTransactionManager transactionManager(DataSource source) {
            return new DataSourceTransactionManager(source);
        }
    }
}
