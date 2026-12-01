package ru.homyakin.seeker.game.event.anomaly;

import java.io.IOException;
import java.lang.reflect.Field;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.sql.Connection;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import javax.sql.DataSource;
import liquibase.Contexts;
import liquibase.LabelExpression;
import liquibase.Liquibase;
import liquibase.database.DatabaseFactory;
import liquibase.database.jvm.JdbcConnection;
import liquibase.resource.ClassLoaderResourceAccessor;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.mockito.Mockito;
import org.postgresql.ds.PGSimpleDataSource;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.EnableTransactionManagement;
import ru.homyakin.seeker.common.models.GroupId;
import ru.homyakin.seeker.game.badge.action.PersonageBadgeService;
import ru.homyakin.seeker.game.battle.Battle;
import ru.homyakin.seeker.game.battle.BattlePersonage;
import ru.homyakin.seeker.game.battle.BattleResult;
import ru.homyakin.seeker.game.battle.EventBattleLogService;
import ru.homyakin.seeker.game.battle.Position;
import ru.homyakin.seeker.game.battle.infra.database.EventBattleLogDao;
import ru.homyakin.seeker.game.battle.targeting.TargetingTactic;
import ru.homyakin.seeker.game.event.anomaly.action.AnomalyBattleService;
import ru.homyakin.seeker.game.event.anomaly.action.AnomalyService;
import ru.homyakin.seeker.game.event.anomaly.entity.Anomaly;
import ru.homyakin.seeker.game.event.anomaly.entity.AnomalyConfig;
import ru.homyakin.seeker.game.event.anomaly.entity.AnomalyPveTemplate;
import ru.homyakin.seeker.game.event.anomaly.entity.AnomalyReward;
import ru.homyakin.seeker.game.event.anomaly.infra.database.AnomalyGvgPostgresDao;
import ru.homyakin.seeker.game.event.anomaly.infra.database.AnomalyPostgresDao;
import ru.homyakin.seeker.game.event.config.EventConfig;
import ru.homyakin.seeker.game.event.launched.LaunchedEvent;
import ru.homyakin.seeker.game.event.launched.LaunchedEventDao;
import ru.homyakin.seeker.game.event.launched.LaunchedEventGroupDao;
import ru.homyakin.seeker.game.event.launched.LaunchedEventService;
import ru.homyakin.seeker.game.event.models.EventResult;
import ru.homyakin.seeker.game.event.models.EventStatus;
import ru.homyakin.seeker.game.event.models.EventType;
import ru.homyakin.seeker.game.event.service.EventService;
import ru.homyakin.seeker.game.group.action.GetGroup;
import ru.homyakin.seeker.game.item.ItemService;
import ru.homyakin.seeker.game.item.catalog.EquipmentCatalogLoader;
import ru.homyakin.seeker.game.item.database.ItemObjectDao;
import ru.homyakin.seeker.game.item.loadout.action.EquipmentLoadoutService;
import ru.homyakin.seeker.game.item.loadout.entity.ResolvedCombatGear;
import ru.homyakin.seeker.game.item.models.Item;
import ru.homyakin.seeker.game.item.models.ItemObject;
import ru.homyakin.seeker.game.item.models.ItemRarity;
import ru.homyakin.seeker.game.outpost.entity.OutpostStorage;
import ru.homyakin.seeker.game.personage.PersonageBattleResultDao;
import ru.homyakin.seeker.game.personage.PersonageConfig;
import ru.homyakin.seeker.game.personage.PersonageDao;
import ru.homyakin.seeker.game.personage.PersonageService;
import ru.homyakin.seeker.game.personage.event.AddPersonageToEventRequest;
import ru.homyakin.seeker.game.personage.event.PersonageEventDao;
import ru.homyakin.seeker.game.personage.event.PersonageEventService;
import ru.homyakin.seeker.game.personage.models.Personage;
import ru.homyakin.seeker.game.personage.models.PersonageId;
import ru.homyakin.seeker.game.personage.power.PowerDisplayService;
import ru.homyakin.seeker.infrastructure.lock.InMemoryLockService;
import ru.homyakin.seeker.infrastructure.lock.LockService;
import ru.homyakin.seeker.utils.JsonUtils;
import ru.homyakin.seeker.utils.TimeUtils;

/** Real PostgreSQL/DAO experiments; requires its own explicit disposable database URL. */
@EnabledIfEnvironmentVariable(named = "SEEKER_ANOMALY_POSTGRES_TEST_URL", matches = ".+")
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@Timeout(value = 60, unit = TimeUnit.SECONDS)
class AnomalyCompletionPostgresIntegrationTest {
    private static final long RANDOM_SEED = 2026111700194L;
    private static final int INITIAL_MONEY = 200;
    private static final int INITIAL_SHARDS = 7;
    private final JsonUtils json = new JsonUtils();
    private String schema;
    private PGSimpleDataSource admin;
    private JdbcTemplate jdbc;
    private ItemObject sword;
    private int objectId;

    @BeforeAll
    void setUp() throws Exception {
        schema = "anomaly_194_" + UUID.randomUUID().toString().replace("-", "");
        admin = dataSource(false);
        new JdbcTemplate(admin).execute("CREATE SCHEMA " + schema);
        jdbc = externalJdbc();
        try (Connection connection = dataSource(true).getConnection()) {
            final var database = DatabaseFactory.getInstance()
                .findCorrectDatabaseImplementation(new JdbcConnection(connection));
            database.setDefaultSchemaName(schema);
            try (final var liquibase = new Liquibase(
                "migrations/main-changelog.xml", new ClassLoaderResourceAccessor(), database
            )) {
                liquibase.update(new Contexts(), new LabelExpression());
            }
        }
        sword = EquipmentCatalogLoader.load().itemObjects()
            .stream().filter(object -> object.code().equals("sword")).findFirst().orElseThrow();
        jdbc.update("INSERT INTO badge (code, locale) VALUES ('standard', '{}') ON CONFLICT (code) DO NOTHING");
        new ItemObjectDao(dataSource(true), json).save(sword);
        objectId = jdbc.queryForObject("SELECT id FROM item_object WHERE code = 'sword'", Integer.class);
        record("database", Map.of("schema", schema,
            "database", jdbc.queryForObject("SELECT current_database()", String.class),
            "version", jdbc.queryForObject("SHOW server_version", String.class),
            "controlledOutcome", "real battle init/log/stats; firstWin branch flag is test-controlled"));
    }

    @AfterAll
    void tearDown() {
        if (admin != null && schema != null) {
            new JdbcTemplate(admin).execute("DROP SCHEMA IF EXISTS " + schema + " CASCADE");
        }
    }

    static Stream<Arguments> routesSizesAndOutcomes() {
        return Stream.of(Route.values()).flatMap(route -> IntStream.rangeClosed(1, 5)
            .boxed().flatMap(size -> Stream.of(true, false)
                .map(victory -> Arguments.of(route, size, victory))));
    }

    @ParameterizedTest(name = "{0}, N={1}, victory={2}")
    @MethodSource("routesSizesAndOutcomes")
    void exactPayoutAndResultsThroughRealServices(Route route, int size, boolean victory) throws Exception {
        final var fixture = fixture(route, size);
        final var before = snapshot(fixture);
        try (final var context = runtime(victory)) {
            final var result = context.getBean(AnomalyService.class).processExpired(fixture.event());
            Assertions.assertInstanceOf(EventResult.AnomalyResult.PveBattleFinished.class, result);
            Assertions.assertEquals(victory, ((EventResult.AnomalyResult.PveBattleFinished) result).victory());
        }
        assertCommitted(fixture, victory, before);
        record("exact-payout", Map.of("route", route, "size", size, "victory", victory,
            "before", before, "after", snapshot(fixture)));
    }

    @ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(ints = {1, 2, 3, 4})
    void fallbackFiltersDepartedAndForeignMembersAndPaysOnlyRemainingRoster(int size) throws Exception {
        final var fixture = fixture(Route.FALLBACK, 5);
        final var foreignGroup = fixture(Route.SAFE, 1).group();
        for (int index = size; index < fixture.members().size(); index++) {
            jdbc.update("UPDATE personage SET member_pgroup_id = ? WHERE id = ?",
                index == size ? foreignGroup.value() : null, fixture.members().get(index).value());
        }
        final var before = snapshot(fixture);
        try (final var context = runtime(true)) {
            final var result = (EventResult.AnomalyResult.PveBattleFinished)
                context.getBean(AnomalyService.class).processExpired(fixture.event());
            Assertions.assertEquals(size, result.personageResults().size());
        }
        final var read = externalJdbc();
        Assertions.assertEquals(size, read.queryForObject(
            "SELECT count(*) FROM personage_raid_result WHERE launched_event_id = ?", Integer.class, fixture.event().id()));
        for (int index = 0; index < fixture.members().size(); index++) {
            final var member = fixture.members().get(index);
            final var reward = index < size ? reward(Route.FALLBACK, true) : AnomalyReward.of(0, 0);
            Assertions.assertEquals(INITIAL_MONEY + reward.money().value(), read.queryForObject(
                "SELECT money FROM personage WHERE id = ?", Integer.class, member.value()));
            Assertions.assertEquals(INITIAL_SHARDS + reward.stormShards().value(), read.queryForObject(
                "SELECT storm_shards FROM personage WHERE id = ?", Integer.class, member.value()));
        }
        final var after = snapshot(fixture);
        Assertions.assertEquals(before.get("items"), after.get("items"));
        Assertions.assertEquals(before.get("ratings"), after.get("ratings"));
        record("reduced-fallback-roster", Map.of("remaining", size, "before", before, "after", after));
    }

    @Test
    void emptyFilteredFallbackDoesNotWriteAPlaceholderBattleOrRewards() throws Exception {
        final var fixture = fixture(Route.FALLBACK, 1);
        jdbc.update("UPDATE personage SET member_pgroup_id = NULL WHERE id = ?", fixture.members().getFirst().value());
        final var before = snapshot(fixture);
        try (final var context = runtime(true)) {
            Assertions.assertThrows(IllegalArgumentException.class,
                () -> context.getBean(AnomalyService.class).processExpired(fixture.event()));
        }
        Assertions.assertEquals(before, snapshot(fixture));
        record("empty-filtered-fallback", Map.of("before", before, "after", snapshot(fixture)));
    }

    @ParameterizedTest
    @EnumSource(Route.class)
    void finalHistoricEventIsReadableAndNotReplayed(Route route) throws Exception {
        final var fixture = fixture(route, 3);
        jdbc.update("UPDATE launched_event SET status_id = ? WHERE id = ?", EventStatus.FAILED.id(), fixture.event().id());
        final var before = snapshot(fixture);
        try (final var context = runtime(true)) {
            final var current = context.getBean(LaunchedEventService.class).getById(fixture.event().id()).orElseThrow();
            Assertions.assertEquals(EventStatus.FAILED, current.status());
            Assertions.assertTrue(context.getBean(AnomalyPostgresDao.class).findByLaunchedEventId(current.id()).isPresent());
            Assertions.assertInstanceOf(EventResult.AnomalyResult.AlreadyFinal.class,
                context.getBean(AnomalyService.class).processExpired(current));
        }
        Assertions.assertEquals(before, snapshot(fixture));
        record("historical-final", Map.of("route", route, "snapshot", before));
    }

    static Stream<Arguments> acceptedVariants() {
        return Stream.of(true, false).flatMap(linked -> Stream.of(true, false)
            .map(victory -> Arguments.of(linked, victory)));
    }

    @ParameterizedTest(name = "accepted linked={0}, controlled flag={1}")
    @MethodSource("acceptedVariants")
    void acceptedCompletionRetainsPvpRewardsRatingAndHistoricalLinkVariants(
        boolean linked, boolean controlledFlag
    ) throws Exception {
        final var pair = acceptedPair(linked);
        final var before = pairSnapshot(pair);
        try (final var context = runtime(controlledFlag)) {
            final var accepted = (Anomaly.Dangerous.Accepted) context.getBean(AnomalyPostgresDao.class)
                .findByLaunchedEventId(pair.host().event().id()).orElseThrow();
            final var completed = context.getBean(AnomalyBattleService.class).fight(pair.host().event(), accepted);
            Assertions.assertInstanceOf(EventResult.AnomalyResult.BattleFinished.class, completed);
        }
        assertPvpCommitted(pair, !controlledFlag, before);
        final var after = pairSnapshot(pair);
        try (final var restarted = runtime(!controlledFlag)) {
            final var current = restarted.getBean(LaunchedEventService.class)
                .getById(pair.host().event().id()).orElseThrow();
            Assertions.assertInstanceOf(EventResult.AnomalyResult.AlreadyFinal.class,
                restarted.getBean(AnomalyService.class).processExpired(current));
        }
        Assertions.assertEquals(after, pairSnapshot(pair));
        record("accepted-completion", Map.of("linked", linked, "controlledFlag", controlledFlag,
            "before", before, "after", after));
    }

    private AcceptedPair acceptedPair(boolean linked) {
        final var host = fixture(Route.FALLBACK, 3);
        final var guest = fixture(Route.FALLBACK, 3);
        final var storage = new AnomalyPostgresDao(dataSource(true), json);
        storage.update(new Anomaly.Dangerous.Accepted(host.event().id(), host.group(), host.members().getFirst(),
            guest.group(), guest.members().getFirst(), linked ? Optional.of(guest.event().id()) : Optional.empty(),
            Optional.empty(), 1234));
        storage.update(new Anomaly.Dangerous.Accepted(guest.event().id(), guest.group(), guest.members().getFirst(),
            host.group(), host.members().getFirst(), linked ? Optional.of(host.event().id()) : Optional.empty(),
            Optional.empty(), 1234));
        jdbc.update("UPDATE personage_to_event SET launched_event_id = ? WHERE launched_event_id = ?",
            host.event().id(), guest.event().id());
        jdbc.update("INSERT INTO launched_event_to_pgroup (launched_event_id, pgroup_id) VALUES (?, ?)",
            host.event().id(), guest.group().value());
        jdbc.update("UPDATE launched_event SET status_id = ? WHERE id = ?", EventStatus.CANCELED.id(), guest.event().id());
        return new AcceptedPair(host, guest, linked);
    }

    private Map<String, Map<String, List<String>>> pairSnapshot(AcceptedPair pair) {
        return Map.of("host", snapshot(pair.host()), "guest", snapshot(pair.guest()));
    }

    private void assertPvpCommitted(
        AcceptedPair pair, boolean hostWins, Map<String, Map<String, List<String>>> before
    ) {
        final var read = externalJdbc();
        Assertions.assertEquals(EventStatus.SUCCESS.id(), status(pair.host()));
        Assertions.assertEquals(EventStatus.CANCELED.id(), status(pair.guest()));
        Assertions.assertEquals(1, read.queryForObject("SELECT count(*) FROM event_battle_log WHERE launched_event_id = ?",
            Integer.class, pair.host().event().id()));
        Assertions.assertEquals(6, read.queryForObject("SELECT count(*) FROM personage_raid_result WHERE launched_event_id = ?",
            Integer.class, pair.host().event().id()));
        for (final var team : List.of(pair.host(), pair.guest())) {
            final boolean won = team == pair.host() ? hostWins : !hostWins;
            Assertions.assertEquals(1234 + (won ? 16 : -16), read.queryForObject(
                "SELECT rating FROM anomaly_rating WHERE pgroup_id = ?", Integer.class, team.group().value()));
            for (final var personage : team.members()) {
                Assertions.assertEquals(INITIAL_MONEY + (won ? 30 : 25), read.queryForObject(
                    "SELECT money FROM personage WHERE id = ?", Integer.class, personage.value()));
                Assertions.assertEquals(INITIAL_SHARDS + (won ? 10 : 8), read.queryForObject(
                    "SELECT storm_shards FROM personage WHERE id = ?", Integer.class, personage.value()));
            }
        }
        final var winner = hostWins ? pair.host().group().value() : pair.guest().group().value();
        Assertions.assertEquals(winner, read.queryForObject(
            "SELECT winner_pgroup_id FROM anomaly WHERE launched_event_id = ?", Long.class, pair.host().event().id()));
        if (pair.linked()) {
            Assertions.assertEquals(winner, read.queryForObject(
                "SELECT winner_pgroup_id FROM anomaly WHERE launched_event_id = ?", Long.class, pair.guest().event().id()));
        }
        final var after = pairSnapshot(pair);
        Assertions.assertEquals(before.get("host").get("items"), after.get("host").get("items"));
        Assertions.assertEquals(before.get("guest").get("items"), after.get("guest").get("items"));
    }

    private Fixture fixture(Route route, int size) {
        final var group = GroupId.from(jdbc.queryForObject("""
            INSERT INTO pgroup (is_active, init_date, next_event_date, next_rumor_date,
                event_intervals_setting, time_zone_setting, name, is_hidden, settings, active_badge_id, raid_level)
            VALUES (true, localtimestamp, localtimestamp, localtimestamp, '[]', '+03:00',
                'Anomaly reward test', false, '{}', (SELECT id FROM badge WHERE code = 'standard'), 1)
            RETURNING id
            """, Long.class));
        jdbc.update("INSERT INTO anomaly_rating (pgroup_id, rating) VALUES (?, 1234)", group.value());
        final var people = new PersonageDao(dataSource(true), json, personageConfig());
        final var members = IntStream.range(0, size).mapToObj(index -> {
            final var id = people.createDefault("Anomaly DB " + index);
            jdbc.update("UPDATE personage SET member_pgroup_id = ?, storm_shards = ? WHERE id = ?",
                group.value(), INITIAL_SHARDS, id.value());
            jdbc.update("""
                INSERT INTO personage_available_badge (personage_id, badge_id, is_active)
                VALUES (?, (SELECT id FROM badge WHERE code = 'standard'), true)
                """, id.value());
            jdbc.update("""
                INSERT INTO item (item_object_id, rarity, personage_id, is_equipped, enhance_level)
                VALUES (?, ?, ?, true, 6)
                """, objectId, ItemRarity.COMMON.ordinal(), id.value());
            return id;
        }).toList();
        final var events = new LaunchedEventDao(dataSource(true), json);
        final int eventId = jdbc.queryForObject("SELECT id FROM event WHERE code = 'anomaly-expedition'", Integer.class);
        final var now = TimeUtils.moscowTime();
        final var event = events.getById(events.save(eventId, now.minusHours(2), now.minusMinutes(1))).orElseThrow();
        // The unrelated create-time group DAO explicitly targets public; completion uses no such query.
        jdbc.update("INSERT INTO launched_event_to_pgroup (launched_event_id, pgroup_id) VALUES (?, ?)",
            event.id(), group.value());
        final var participants = new PersonageEventDao(dataSource(true), json);
        members.forEach(id -> participants.save(new AddPersonageToEventRequest(event.id(), id, Optional.empty(), 0)));
        final var storage = new AnomalyPostgresDao(dataSource(true), json);
        storage.save(route == Route.SAFE
            ? new Anomaly.Safe(event.id(), group, members.getFirst(), AnomalyPveTemplate.ASH_WIND,
                Anomaly.Safe.Phase.PVE_WAITING)
            : new Anomaly.Dangerous.Searching(event.id(), group, members.getFirst(), 1234));
        return new Fixture(route, group, members, event);
    }

    private AnnotationConfigApplicationContext runtime(boolean victory) throws Exception {
        final var context = new AnnotationConfigApplicationContext();
        final var source = dataSource(true);
        final var loadouts = Mockito.mock(EquipmentLoadoutService.class);
        Mockito.when(loadouts.resolveCombatGear(Mockito.anyList(), Mockito.eq(EventType.ANOMALY)))
            .thenAnswer(invocation -> {
                final List<Personage> participants = invocation.getArgument(0);
                final var gear = new ResolvedCombatGear(
                    List.of(new Item(sword, Optional.empty(), ItemRarity.COMMON, 6)),
                    Position.FRONT, TargetingTactic.THREAT
                );
                final var map = new LinkedHashMap<PersonageId, ResolvedCombatGear>();
                participants.forEach(person -> map.put(person.id(), gear));
                return map;
            });
        context.registerBean(DataSource.class, () -> source);
        context.registerBean(JsonUtils.class, () -> json);
        context.registerBean(PersonageConfig.class, AnomalyCompletionPostgresIntegrationTest::personageConfig);
        context.registerBean(EventConfig.class, () -> new EventConfig(Duration.ofHours(1), 1));
        context.registerBean(AnomalyConfig.class, AnomalyCompletionPostgresIntegrationTest::anomalyConfig);
        context.registerBean(LockService.class, InMemoryLockService::new);
        context.registerBean(EquipmentLoadoutService.class, () -> loadouts);
        context.registerBean(PersonageBadgeService.class, () -> Mockito.mock(PersonageBadgeService.class));
        context.registerBean(ItemService.class, () -> Mockito.mock(ItemService.class));
        context.registerBean(PowerDisplayService.class, () -> Mockito.mock(PowerDisplayService.class));
        context.registerBean(GetGroup.class, () -> Mockito.mock(GetGroup.class));
        context.registerBean(OutpostStorage.class, () -> Mockito.mock(OutpostStorage.class));
        context.registerBean(EventService.class, () -> Mockito.mock(EventService.class));
        context.register(RuntimeConfiguration.class, PersonageDao.class, PersonageBattleResultDao.class,
            EventBattleLogDao.class, LaunchedEventDao.class, AnomalyPostgresDao.class,
            PersonageService.class, PersonageEventDao.class, PersonageEventService.class,
            EventBattleLogService.class, LaunchedEventGroupDao.class, LaunchedEventService.class,
            AnomalyGvgPostgresDao.class, AnomalyBattleService.class, AnomalyService.class);
        try {
            context.refresh();
            final var battleService = context.getBean(AnomalyBattleService.class);
            final Field field = AnomalyBattleService.class.getDeclaredField("battle");
            field.setAccessible(true);
            field.set(battleService, new ControlledBattle(victory));
            return context;
        } catch (Exception failure) {
            context.close();
            throw failure;
        }
    }

    private Map<String, List<String>> snapshot(Fixture fixture) {
        final var read = externalJdbc();
        final var result = new LinkedHashMap<String, List<String>>();
        result.put("event", rows(read, "SELECT to_jsonb(row)::text FROM launched_event row WHERE id = ?", fixture.event().id()));
        result.put("anomaly", rows(read, "SELECT to_jsonb(row)::text FROM anomaly row WHERE launched_event_id = ?", fixture.event().id()));
        result.put("log", rows(read, """
            SELECT json_build_object('id', launched_event_id, 'init', md5(init::text), 'log', md5(log::text))::text
            FROM event_battle_log WHERE launched_event_id = ?
            """, fixture.event().id()));
        result.put("personages", rows(read, """
            SELECT to_jsonb(row)::text FROM personage row WHERE id IN
                (SELECT personage_id FROM personage_to_event WHERE launched_event_id = ?) ORDER BY id
            """, fixture.event().id()));
        result.put("personageNonWalletFields", rows(read, """
            SELECT (to_jsonb(row) - 'money' - 'storm_shards')::text FROM personage row WHERE id IN
                (SELECT personage_id FROM personage_to_event WHERE launched_event_id = ?) ORDER BY id
            """, fixture.event().id()));
        result.put("items", rows(read, """
            SELECT to_jsonb(row)::text FROM item row WHERE personage_id IN
                (SELECT personage_id FROM personage_to_event WHERE launched_event_id = ?) ORDER BY id
            """, fixture.event().id()));
        result.put("results", rows(read, "SELECT to_jsonb(row)::text FROM personage_raid_result row WHERE launched_event_id = ? ORDER BY personage_id",
            fixture.event().id()));
        result.put("ratings", rows(read, "SELECT to_jsonb(row)::text FROM anomaly_rating row WHERE pgroup_id = ?", fixture.group().value()));
        result.put("groupStats", rows(read, "SELECT to_jsonb(row)::text FROM pgroup_battle_result row WHERE launched_event_id = ?", fixture.event().id()));
        return result;
    }

    private static List<String> rows(JdbcTemplate read, String sql, long id) {
        return read.queryForList(sql, String.class, id);
    }

    private void assertCommitted(Fixture fixture, boolean victory, Map<String, List<String>> before) {
        final var reward = reward(fixture.route(), victory);
        Assertions.assertEquals(victory ? EventStatus.SUCCESS.id() : EventStatus.FAILED.id(), status(fixture));
        final var read = externalJdbc();
        Assertions.assertEquals(1, read.queryForObject("SELECT count(*) FROM event_battle_log WHERE launched_event_id = ?",
            Integer.class, fixture.event().id()));
        Assertions.assertEquals(fixture.members().size(), read.queryForObject(
            "SELECT count(*) FROM personage_raid_result WHERE launched_event_id = ?", Integer.class, fixture.event().id()));
        for (final var member : fixture.members()) {
            Assertions.assertEquals(INITIAL_MONEY + reward.money().value(), read.queryForObject(
                "SELECT money FROM personage WHERE id = ?", Integer.class, member.value()));
            Assertions.assertEquals(INITIAL_SHARDS + reward.stormShards().value(), read.queryForObject(
                "SELECT storm_shards FROM personage WHERE id = ?", Integer.class, member.value()));
            Assertions.assertEquals(reward.money().value(), read.queryForObject(
                "SELECT reward FROM personage_raid_result WHERE personage_id = ? AND launched_event_id = ?",
                Integer.class, member.value(), fixture.event().id()));
            Assertions.assertEquals(reward.stormShards().value(), read.queryForObject(
                "SELECT storm_shards FROM personage_raid_result WHERE personage_id = ? AND launched_event_id = ?",
                Integer.class, member.value(), fixture.event().id()));
            Assertions.assertTrue(read.queryForObject("""
                SELECT stats IS NOT NULL AND generated_item_id IS NULL AND generated_contraband_id IS NULL
                FROM personage_raid_result WHERE personage_id = ? AND launched_event_id = ?
                """, Boolean.class, member.value(), fixture.event().id()));
        }
        final var after = snapshot(fixture);
        Assertions.assertEquals(before.get("items"), after.get("items"));
        Assertions.assertEquals(before.get("personageNonWalletFields"), after.get("personageNonWalletFields"));
        Assertions.assertEquals(before.get("ratings"), after.get("ratings"));
        Assertions.assertEquals(before.get("groupStats"), after.get("groupStats"));
    }

    private int status(Fixture fixture) {
        return externalJdbc().queryForObject("SELECT status_id FROM launched_event WHERE id = ?",
            Integer.class, fixture.event().id());
    }

    private JdbcTemplate externalJdbc() {
        final var result = new JdbcTemplate(dataSource(true));
        result.setQueryTimeout(10);
        return result;
    }

    private PGSimpleDataSource dataSource(boolean scoped) {
        final var source = new PGSimpleDataSource();
        final var url = System.getenv("SEEKER_ANOMALY_POSTGRES_TEST_URL");
        if (url == null || url.isBlank()) {
            throw new IllegalStateException("Explicit disposable anomaly test database URL required");
        }
        source.setUrl(url);
        source.setUser(requiredEnvironment("SEEKER_ANOMALY_POSTGRES_TEST_USER"));
        source.setPassword(requiredEnvironment("SEEKER_ANOMALY_POSTGRES_TEST_PASSWORD"));
        source.setConnectTimeout(5);
        source.setSocketTimeout(20);
        source.setOptions("-c statement_timeout=10000 -c lock_timeout=5000");
        if (scoped) {
            source.setCurrentSchema(schema);
        }
        return source;
    }

    private static String requiredEnvironment(String name) {
        final var value = System.getenv(name);
        if (value == null || value.isBlank()) {
            throw new IllegalStateException("Explicit isolated database setting missing: " + name);
        }
        return value;
    }

    private void record(String scenario, Map<String, ?> details) throws IOException {
        final var output = System.getenv("SEEKER_ANOMALY_PG_EVIDENCE");
        if (output == null || output.isBlank()) {
            return;
        }
        final var row = new LinkedHashMap<String, Object>();
        row.put("scenario", scenario);
        row.put("details", details);
        Files.writeString(Path.of(output), json.mapToPostgresJson(row).getValue() + "\n",
            StandardOpenOption.CREATE, StandardOpenOption.APPEND);
    }

    private static PersonageConfig personageConfig() {
        return new PersonageConfig(Duration.ofHours(8), INITIAL_MONEY, 100);
    }

    private static AnomalyConfig anomalyConfig() {
        final var config = Mockito.mock(AnomalyConfig.class);
        Mockito.when(config.partySize()).thenReturn(5);
        Mockito.when(config.gatheringDuration()).thenReturn(Duration.ofMinutes(10));
        Mockito.when(config.safePveDuration()).thenReturn(Duration.ofMinutes(5));
        Mockito.when(config.dangerousSearchDuration()).thenReturn(Duration.ofMinutes(30));
        Mockito.when(config.initialRating()).thenReturn(1000);
        Mockito.when(config.eloK()).thenReturn(32);
        Mockito.when(config.pveWinReward()).thenReturn(reward(Route.SAFE, true));
        Mockito.when(config.pveLoseReward()).thenReturn(reward(Route.SAFE, false));
        Mockito.when(config.gvgFallbackWinReward()).thenReturn(reward(Route.FALLBACK, true));
        Mockito.when(config.gvgFallbackLoseReward()).thenReturn(reward(Route.FALLBACK, false));
        Mockito.when(config.gvgWinReward()).thenReturn(AnomalyReward.of(30, 10));
        Mockito.when(config.gvgLoseReward()).thenReturn(AnomalyReward.of(25, 8));
        return config;
    }

    private static AnomalyReward reward(Route route, boolean victory) {
        return route == Route.SAFE ? AnomalyReward.of(victory ? 10 : 5, victory ? 2 : 1)
            : AnomalyReward.of(victory ? 20 : 15, victory ? 5 : 3);
    }

    enum Route { SAFE, FALLBACK }

    private record Fixture(Route route, GroupId group, List<PersonageId> members, LaunchedEvent event) { }

    private record AcceptedPair(Fixture host, Fixture guest, boolean linked) { }

    /** Branch control is deliberately not evidence about anomaly difficulty or battle correctness. */
    private static final class ControlledBattle extends Battle {
        private final boolean victory;

        private ControlledBattle(boolean victory) {
            super(RANDOM_SEED);
            this.victory = victory;
        }

        @Override
        public BattleResult process(List<BattlePersonage> first, List<BattlePersonage> second) {
            final var actual = super.process(first, second, 200);
            return new BattleResult(actual.initState(), actual.actionLog(), actual.rounds(), !victory, actual.personageStats());
        }
    }

    @Configuration(proxyBeanMethods = false)
    @EnableTransactionManagement(proxyTargetClass = true)
    static class RuntimeConfiguration {
        @Bean
        PlatformTransactionManager transactionManager(DataSource source) {
            final var result = new DataSourceTransactionManager(source);
            result.setDefaultTimeout(15);
            return result;
        }
    }
}
