package ru.homyakin.seeker.game.event.raid.processing;

import java.lang.reflect.Field;
import java.sql.Connection;
import java.time.Duration;
import java.time.ZoneOffset;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.stream.IntStream;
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
import org.mockito.Mockito;
import org.postgresql.ds.PGSimpleDataSource;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.EnableTransactionManagement;
import ru.homyakin.seeker.common.models.GroupId;
import ru.homyakin.seeker.game.badge.action.PersonageBadgeService;
import ru.homyakin.seeker.game.battle.Battle;
import ru.homyakin.seeker.game.battle.BattlePersonage;
import ru.homyakin.seeker.game.battle.BattleResult;
import ru.homyakin.seeker.game.battle.BattleTempoVersion;
import ru.homyakin.seeker.game.battle.EventBattleLogService;
import ru.homyakin.seeker.game.battle.PlayerCombatConfig;
import ru.homyakin.seeker.game.battle.Position;
import ru.homyakin.seeker.game.battle.infra.database.EventBattleLogDao;
import ru.homyakin.seeker.game.battle.skill.scaling.SkillFormulaVersion;
import ru.homyakin.seeker.game.battle.targeting.TargetingTactic;
import ru.homyakin.seeker.game.event.config.EventConfig;
import ru.homyakin.seeker.game.event.database.GroupEventServiceDao;
import ru.homyakin.seeker.game.event.database.GroupTgLaunchedEventDao;
import ru.homyakin.seeker.game.event.launched.LaunchedEvent;
import ru.homyakin.seeker.game.event.launched.LaunchedEventDao;
import ru.homyakin.seeker.game.event.launched.LaunchedEventGroupDao;
import ru.homyakin.seeker.game.event.launched.LaunchedEventService;
import ru.homyakin.seeker.game.event.launched.RaidParams;
import ru.homyakin.seeker.game.event.models.EventResult;
import ru.homyakin.seeker.game.event.models.EventStatus;
import ru.homyakin.seeker.game.event.models.EventType;
import ru.homyakin.seeker.game.event.raid.RaidConfig;
import ru.homyakin.seeker.game.event.raid.RaidDao;
import ru.homyakin.seeker.game.event.raid.RaidService;
import ru.homyakin.seeker.game.event.raid.generator.RaidGenerator;
import ru.homyakin.seeker.game.event.service.GroupEventService;
import ru.homyakin.seeker.game.group.action.UpdateGroupParameters;
import ru.homyakin.seeker.game.group.entity.CreateGroupRequest;
import ru.homyakin.seeker.game.group.entity.EventIntervals;
import ru.homyakin.seeker.game.group.entity.GroupSettings;
import ru.homyakin.seeker.game.group.infra.database.GroupPostgresDao;
import ru.homyakin.seeker.game.item.ItemService;
import ru.homyakin.seeker.game.item.catalog.EquipmentCatalogLoader;
import ru.homyakin.seeker.game.item.catalog.EquipmentCatalogVersion;
import ru.homyakin.seeker.game.item.loadout.action.EquipmentLoadoutService;
import ru.homyakin.seeker.game.item.loadout.entity.ResolvedCombatGear;
import ru.homyakin.seeker.game.item.models.Item;
import ru.homyakin.seeker.game.item.models.ItemObject;
import ru.homyakin.seeker.game.item.models.ItemRarity;
import ru.homyakin.seeker.game.outpost.action.GroupPassiveEffectsService;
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

/**
 * Characterizes the current ordinary-raid completion with real PostgreSQL writes, without an outer transaction.
 * Combat outcome, reward amount, equipment resolution and the no-drop branch are controlled service inputs;
 * this experiment makes no claim about balance. No persistence DAO is mocked or bypassed on retry.
 */
@EnabledIfEnvironmentVariable(named = "SEEKER_RAID_POSTGRES_TEST_URL", matches = ".+")
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@Timeout(value = 60, unit = TimeUnit.SECONDS)
class RaidCompletionRiskPostgresTest {
    private static final int INITIAL_MONEY = 200;
    private static final int CONTROLLED_REWARD = 17;
    private static final int INITIAL_RAID_LEVEL = 10;
    private static final String FAULT = "raid-21.1-after-first-payout";
    private final JsonUtils json = new JsonUtils();
    private String schema;
    private PGSimpleDataSource admin;
    private JdbcTemplate jdbc;
    private ItemObject sword;
    private int eventId;

    @BeforeAll
    void setUp() throws Exception {
        schema = "raid_211_" + UUID.randomUUID().toString().replace("-", "");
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
        jdbc.update("INSERT INTO badge (code, locale) VALUES ('standard', '{}') ON CONFLICT (code) DO NOTHING");
        eventId = jdbc.queryForObject("""
            INSERT INTO event (type_id, code, is_enabled) VALUES (?, 'wolfpack', true)
            ON CONFLICT (type_id, code) DO UPDATE SET is_enabled = true RETURNING id
            """, Integer.class, EventType.RAID.id());
        jdbc.update("INSERT INTO raid (event_id, locale) VALUES (?, '{}') ON CONFLICT (event_id) DO NOTHING", eventId);
        sword = EquipmentCatalogLoader.loadValidated(EquipmentCatalogVersion.SCALING_V5).itemObjects()
            .stream().filter(object -> object.code().equals("sword")).findFirst().orElseThrow();
    }

    @AfterAll
    void tearDown() {
        if (admin != null && schema != null) {
            new JdbcTemplate(admin).execute("DROP SCHEMA IF EXISTS " + schema + " CASCADE");
        }
    }

    @Test
    void ordinaryCompletionPersistsJournalPayoutsResultsAndFinalStatus() throws Exception {
        final var fixture = fixture();
        try (final var context = runtime(false)) {
            final var result = Assertions.assertInstanceOf(EventResult.RaidResult.Completed.class,
                context.getBean(RaidProcessing.class).process(fixture.event()));
            Assertions.assertEquals(EventResult.RaidResult.Completed.Status.SUCCESS, result.status());
        }
        final var committed = snapshot(fixture);
        Assertions.assertEquals(List.of(INITIAL_MONEY + CONTROLLED_REWARD, INITIAL_MONEY + CONTROLLED_REWARD),
            committed.money());
        Assertions.assertEquals(EventStatus.SUCCESS.id(), committed.status());
        Assertions.assertEquals(1, committed.journal().size());
        Assertions.assertEquals(2, committed.results().size());
        Assertions.assertEquals(INITIAL_RAID_LEVEL + 1, committed.raidLevel());
        Assertions.assertEquals(List.of(CONTROLLED_REWARD, CONTROLLED_REWARD), externalJdbc().queryForList(
            "SELECT reward FROM personage_raid_result WHERE launched_event_id = ? ORDER BY personage_id",
            Integer.class, fixture.event().id()));
        record("normal-completion", committed);
    }

    @Test
    void firstPayoutSurvivesFailureButFreshRetryStopsAtExistingJournalBeforeAnotherPayout() throws Exception {
        final var fixture = fixture();
        try (final var context = runtime(true)) {
            final var failure = Assertions.assertThrows(IllegalStateException.class,
                () -> context.getBean(RaidProcessing.class).process(fixture.event()));
            Assertions.assertEquals(FAULT, failure.getMessage());
        }
        // Every snapshot uses independent connections after the failed context has been closed.
        final var partial = snapshot(fixture);
        Assertions.assertEquals(List.of(INITIAL_MONEY, INITIAL_MONEY + CONTROLLED_REWARD),
            partial.money().stream().sorted().toList());
        Assertions.assertEquals(EventStatus.LAUNCHED.id(), partial.status());
        Assertions.assertEquals(1, partial.journal().size());
        Assertions.assertTrue(partial.results().isEmpty());
        Assertions.assertEquals(INITIAL_RAID_LEVEL, partial.raidLevel());
        try (final var restarted = runtime(false)) {
            final var fresh = restarted.getBean(LaunchedEventService.class).getById(fixture.event().id()).orElseThrow();
            Assertions.assertEquals(EventStatus.LAUNCHED, fresh.status());
            assertJournalCollision(() -> restarted.getBean(RaidProcessing.class).process(fresh));
        }
        Assertions.assertEquals(partial, snapshot(fixture),
            "The unchanged journal PK prevents retry before any second payout; the partial completion remains stuck");
        record("partial-completion-and-blocked-retry", partial);
    }

    @Test
    void finalEventReplayWithFreshAndStaleSnapshotsCollidesWithJournalAndDoesNotPayAgain() throws Exception {
        final var fixture = fixture();
        final var stale = fixture.event();
        try (final var context = runtime(false)) {
            context.getBean(RaidProcessing.class).process(stale);
        }
        final var completed = snapshot(fixture);
        try (final var restarted = runtime(false)) {
            final var fresh = restarted.getBean(LaunchedEventService.class).getById(stale.id()).orElseThrow();
            Assertions.assertEquals(EventStatus.SUCCESS, fresh.status());
            Assertions.assertEquals(EventStatus.LAUNCHED, stale.status());
            assertJournalCollision(() -> restarted.getBean(RaidProcessing.class).process(fresh));
            Assertions.assertEquals(completed, snapshot(fixture));
            assertJournalCollision(() -> restarted.getBean(RaidProcessing.class).process(stale));
        }
        Assertions.assertEquals(completed, snapshot(fixture));
        record("final-fresh-and-stale-replay-blocked", completed);
    }

    private Fixture fixture() {
        final var now = TimeUtils.moscowTime();
        final var group = new GroupPostgresDao(dataSource(true), json).create(new CreateGroupRequest(
            true, "Raid completion", now, now, now,
            new GroupSettings(ZoneOffset.ofHours(3), new EventIntervals(List.of()), false, true), INITIAL_RAID_LEVEL
        ));
        final var people = new PersonageDao(dataSource(true), json, personageConfig());
        final var members = IntStream.range(0, 2).mapToObj(index -> {
            final var id = people.createDefault("Raid DB " + index);
            jdbc.update("UPDATE personage SET member_pgroup_id = ? WHERE id = ?", group.value(), id.value());
            jdbc.update("""
                INSERT INTO personage_available_badge (personage_id, badge_id, is_active)
                VALUES (?, (SELECT id FROM badge WHERE code = 'standard'), true)
                """, id.value());
            return id;
        }).toList();
        final var events = new LaunchedEventDao(dataSource(true), json);
        final var launchedId = events.save(eventId, now.minusHours(2), now.minusMinutes(1),
            Optional.of(new RaidParams(INITIAL_RAID_LEVEL, 0)));
        // The unrelated create-time group DAO explicitly targets public; completion reads the scoped table.
        jdbc.update("INSERT INTO launched_event_to_pgroup (launched_event_id, pgroup_id) VALUES (?, ?)",
            launchedId, group.value());
        final var participants = new PersonageEventDao(dataSource(true), json);
        members.forEach(id -> participants.save(new AddPersonageToEventRequest(launchedId, id, Optional.empty(), 0)));
        return new Fixture(group, events.getById(launchedId).orElseThrow());
    }

    private AnnotationConfigApplicationContext runtime(boolean failAfterFirstPayout) throws Exception {
        final var context = new AnnotationConfigApplicationContext();
        final var loadouts = Mockito.mock(EquipmentLoadoutService.class);
        Mockito.when(loadouts.resolveCombatGear(Mockito.anyList(), Mockito.eq(EventType.RAID)))
            .thenAnswer(invocation -> {
                final List<Personage> participants = invocation.getArgument(0);
                final var gear = new ResolvedCombatGear(
                    List.of(new Item(sword, Optional.empty(), ItemRarity.COMMON, 0)),
                    Position.FRONT, TargetingTactic.THREAT
                );
                final var result = new LinkedHashMap<PersonageId, ResolvedCombatGear>();
                participants.forEach(person -> result.put(person.id(), gear));
                return result;
            });
        final var drops = Mockito.mock(RaidItemGenerator.class);
        Mockito.when(drops.generateItem(Mockito.anyBoolean(), Mockito.any(), Mockito.anyBoolean(),
            Mockito.anyInt(), Mockito.anyInt())).thenAnswer(_ -> {
                // RaidProcessing calls this immediately after its real per-personage addMoney write.
                if (failAfterFirstPayout) {
                    throw new IllegalStateException(FAULT);
                }
                return Optional.empty();
            });
        final var rewards = Mockito.mock(RaidRewardGenerator.class);
        Mockito.when(rewards.calculateReward(Mockito.anyBoolean(), Mockito.any(), Mockito.anyBoolean(), Mockito.anyInt()))
            .thenReturn(CONTROLLED_REWARD);
        final var combat = new PlayerCombatConfig();
        combat.setVersion(SkillFormulaVersion.SCALING_SKILLS_V3);
        combat.setTempoVersion(BattleTempoVersion.ACCELERATED_V1);
        context.registerBean(DataSource.class, () -> dataSource(true));
        context.registerBean(JsonUtils.class, () -> json);
        context.registerBean(PersonageConfig.class, RaidCompletionRiskPostgresTest::personageConfig);
        context.registerBean(EventConfig.class, () -> new EventConfig(Duration.ofHours(1), 1));
        context.registerBean(RaidConfig.class, () -> new RaidConfig(1));
        context.registerBean(PlayerCombatConfig.class, () -> combat);
        context.registerBean(LockService.class, InMemoryLockService::new);
        context.registerBean(EquipmentLoadoutService.class, () -> loadouts);
        context.registerBean(RaidItemGenerator.class, () -> drops);
        context.registerBean(RaidRewardGenerator.class, () -> rewards);
        context.registerBean(GroupPassiveEffectsService.class, () -> Mockito.mock(GroupPassiveEffectsService.class));
        context.registerBean(PersonageBadgeService.class, () -> Mockito.mock(PersonageBadgeService.class));
        context.registerBean(ItemService.class, () -> Mockito.mock(ItemService.class));
        context.registerBean(PowerDisplayService.class, () -> Mockito.mock(PowerDisplayService.class));
        context.register(RuntimeConfiguration.class, PersonageDao.class, PersonageBattleResultDao.class,
            PersonageService.class, PersonageEventDao.class, PersonageEventService.class,
            LaunchedEventDao.class, LaunchedEventGroupDao.class, LaunchedEventService.class,
            RaidDao.class, RaidService.class, RaidGenerator.class, RaidProcessing.class,
            GroupTgLaunchedEventDao.class, GroupEventServiceDao.class, GroupPostgresDao.class,
            UpdateGroupParameters.class, GroupEventService.class, EventBattleLogDao.class, EventBattleLogService.class);
        try {
            context.refresh();
            final Field battle = RaidProcessing.class.getDeclaredField("battle");
            battle.setAccessible(true);
            battle.set(context.getBean(RaidProcessing.class), new ControlledBattle());
            return context;
        } catch (Exception failure) {
            context.close();
            throw failure;
        }
    }

    private Snapshot snapshot(Fixture fixture) {
        final var read = externalJdbc();
        final var id = fixture.event().id();
        return new Snapshot(
            read.queryForObject("SELECT status_id FROM launched_event WHERE id = ?", Integer.class, id),
            read.queryForList("""
                SELECT money FROM personage WHERE id IN
                    (SELECT personage_id FROM personage_to_event WHERE launched_event_id = ?) ORDER BY id
                """, Integer.class, id),
            read.queryForList("SELECT md5(init::text || log::text) FROM event_battle_log WHERE launched_event_id = ?",
                String.class, id),
            read.queryForList("""
                SELECT json_build_object('personage', personage_id, 'reward', reward, 'stats', md5(stats::text))::text
                FROM personage_raid_result WHERE launched_event_id = ? ORDER BY personage_id
                """, String.class, id),
            read.queryForObject("SELECT raid_level FROM pgroup WHERE id = ?", Integer.class, fixture.group().value())
        );
    }

    private static void assertJournalCollision(Runnable completion) {
        final var failure = Assertions.assertThrows(DuplicateKeyException.class, completion::run);
        Assertions.assertTrue(failure.getMessage().contains("event_battle_log"),
            "Retry must stop at the existing battle journal, not a later result constraint");
    }

    private void record(String scenario, Snapshot snapshot) {
        System.out.println("raid-21.1 " + json.mapToPostgresJson(Map.of("scenario", scenario, "snapshot", snapshot)).getValue());
    }

    private JdbcTemplate externalJdbc() {
        return new JdbcTemplate(dataSource(true));
    }

    private PGSimpleDataSource dataSource(boolean scoped) {
        final var source = new PGSimpleDataSource();
        source.setUrl(requiredEnvironment("SEEKER_RAID_POSTGRES_TEST_URL"));
        source.setUser(requiredEnvironment("SEEKER_RAID_POSTGRES_TEST_USER"));
        source.setPassword(requiredEnvironment("SEEKER_RAID_POSTGRES_TEST_PASSWORD"));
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
            throw new IllegalStateException("Explicit isolated raid test database setting missing: " + name);
        }
        return value;
    }

    private static PersonageConfig personageConfig() {
        return new PersonageConfig(Duration.ofHours(8), INITIAL_MONEY, 100);
    }

    private record Fixture(GroupId group, LaunchedEvent event) { }

    private record Snapshot(int status, List<Integer> money, List<String> journal, List<String> results, int raidLevel) { }

    /** Keeps actual generated init/log/stats; only the completion branch is forced to a victory. */
    private static final class ControlledBattle extends Battle {
        private ControlledBattle() {
            super(20261130211L);
        }

        @Override
        public BattleResult process(List<BattlePersonage> first, List<BattlePersonage> second, BattleTempoVersion tempo) {
            final var actual = super.process(first, second, 200, tempo);
            return new BattleResult(actual.initState(), actual.actionLog(), actual.rounds(), false, actual.personageStats());
        }
    }

    @Configuration(proxyBeanMethods = false)
    @EnableTransactionManagement(proxyTargetClass = true)
    static class RuntimeConfiguration {
        @Bean
        PlatformTransactionManager transactionManager(DataSource source) {
            return new DataSourceTransactionManager(source);
        }
    }
}
