package ru.homyakin.seeker.game.event.anomaly;

import com.fasterxml.jackson.core.type.TypeReference;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.sql.Connection;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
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
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.mockito.ArgumentCaptor;
import org.mockito.Mockito;
import org.postgresql.ds.PGSimpleDataSource;
import org.springframework.aop.support.AopUtils;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.EnableTransactionManagement;
import ru.homyakin.seeker.common.models.GroupId;
import ru.homyakin.seeker.game.badge.action.PersonageBadgeService;
import ru.homyakin.seeker.game.battle.BattleInitState;
import ru.homyakin.seeker.game.battle.BattlePersonage;
import ru.homyakin.seeker.game.battle.BattleResult;
import ru.homyakin.seeker.game.battle.BattleTempoVersion;
import ru.homyakin.seeker.game.battle.EventBattleLogService;
import ru.homyakin.seeker.game.battle.PlayerCombatConfig;
import ru.homyakin.seeker.game.battle.Position;
import ru.homyakin.seeker.game.battle.infra.database.EventBattleLogDao;
import ru.homyakin.seeker.game.battle.skill.active_impl.ActiveEnum;
import ru.homyakin.seeker.game.battle.skill.scaling.SkillFormulaVersion;
import ru.homyakin.seeker.game.battle.targeting.TargetingTactic;
import ru.homyakin.seeker.game.effect.Effect;
import ru.homyakin.seeker.game.effect.EffectCharacteristic;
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
import ru.homyakin.seeker.game.group.entity.personage.GroupPersonageStorage;
import ru.homyakin.seeker.game.group.entity.personage.PersonageMemberGroup;
import ru.homyakin.seeker.game.item.DefaultItemProvider;
import ru.homyakin.seeker.game.item.ItemService;
import ru.homyakin.seeker.game.item.catalog.EquipmentCatalogLoader;
import ru.homyakin.seeker.game.item.catalog.EquipmentCatalogVersion;
import ru.homyakin.seeker.game.item.catalog.EquipmentReleaseConfig;
import ru.homyakin.seeker.game.item.database.ItemCatalogLifecycleDao;
import ru.homyakin.seeker.game.item.database.ItemDao;
import ru.homyakin.seeker.game.item.database.ItemModifierDao;
import ru.homyakin.seeker.game.item.database.ItemObjectDao;
import ru.homyakin.seeker.game.item.loadout.action.EquipmentLoadoutService;
import ru.homyakin.seeker.game.item.loadout.infra.postgres.EquipmentLoadoutDao;
import ru.homyakin.seeker.game.item.modifier.ItemModifierService;
import ru.homyakin.seeker.game.item.models.ItemRarity;
import ru.homyakin.seeker.game.outpost.action.GroupPassiveEffectsService;
import ru.homyakin.seeker.game.outpost.entity.OutpostStorage;
import ru.homyakin.seeker.game.personage.PersonageBattleResultDao;
import ru.homyakin.seeker.game.personage.PersonageConfig;
import ru.homyakin.seeker.game.personage.PersonageDao;
import ru.homyakin.seeker.game.personage.PersonageService;
import ru.homyakin.seeker.game.personage.event.AddPersonageToEventRequest;
import ru.homyakin.seeker.game.personage.event.PersonageEventDao;
import ru.homyakin.seeker.game.personage.event.PersonageEventService;
import ru.homyakin.seeker.game.personage.models.PersonageId;
import ru.homyakin.seeker.game.personage.models.effect.PersonageEffect;
import ru.homyakin.seeker.game.personage.models.effect.PersonageEffectType;
import ru.homyakin.seeker.game.personage.models.effect.PersonageEffects;
import ru.homyakin.seeker.game.personage.power.PowerDisplayService;
import ru.homyakin.seeker.infrastructure.lock.InMemoryLockService;
import ru.homyakin.seeker.infrastructure.lock.LockService;
import ru.homyakin.seeker.utils.JsonUtils;
import ru.homyakin.seeker.utils.RandomUtils;
import ru.homyakin.seeker.utils.TimeUtils;

/** Final compatibility checks use actual outcomes, persisted loadouts and a separate explicit PostgreSQL. */
@EnabledIfEnvironmentVariable(named = "SEEKER_ANOMALY_POSTGRES_TEST_URL", matches = ".+")
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@Timeout(value = 60, unit = TimeUnit.SECONDS)
class AnomalyAcceptanceCompatibilityTest {
    private static final int INITIAL_MONEY = 200;
    private static final int INITIAL_SHARDS = 7;
    private final JsonUtils json = new JsonUtils();
    private String schema;
    private PGSimpleDataSource admin;
    private JdbcTemplate jdbc;
    private int bowId;
    private int swordId;
    private int modifierId;

    @BeforeAll
    void setUp() throws Exception {
        schema = "anomaly_195_" + UUID.randomUUID().toString().replace("-", "");
        admin = source(false);
        new JdbcTemplate(admin).execute("CREATE SCHEMA " + schema);
        jdbc = externalJdbc();
        try (Connection connection = source(true).getConnection()) {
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
        final var catalog = EquipmentCatalogLoader.loadValidated(EquipmentCatalogVersion.SCALING_V5);
        final var objects = new ItemObjectDao(source(true), json);
        catalog.itemObjects().stream().filter(item -> Set.of("bow", "sword").contains(item.code()))
            .forEach(item -> objects.save(item, false));
        final var modifier = catalog.modifiers().stream()
            .filter(item -> item.activeEnum() == ActiveEnum.BERSERK).findFirst().orElseThrow();
        new ItemModifierDao(source(true), json).save(modifier, false);
        bowId = jdbc.queryForObject("SELECT id FROM item_object WHERE code = 'bow'", Integer.class);
        swordId = jdbc.queryForObject("SELECT id FROM item_object WHERE code = 'sword'", Integer.class);
        modifierId = jdbc.queryForObject("SELECT id FROM item_modifier WHERE active_enum = 'BERSERK'", Integer.class);
        // Only this throwaway schema selects the V5 free-slot defaults; there is no application release startup.
        final var lifecycle = new ItemCatalogLifecycleDao(source(true));
        lifecycle.registerStagedIfMissing(EquipmentCatalogVersion.SCALING_V5);
        lifecycle.activateIfStaged(EquipmentCatalogVersion.SCALING_V5);
        record("database", Map.of("schema", schema,
            "database", jdbc.queryForObject("SELECT current_database()", String.class),
            "version", jdbc.queryForObject("SHOW server_version", String.class),
            "outcome", "actual unmodified Battle and persisted ANOMALY loadout"));
    }

    @AfterAll
    void tearDown() {
        if (admin != null && schema != null) {
            new JdbcTemplate(admin).execute("DROP SCHEMA IF EXISTS " + schema + " CASCADE");
        }
    }

    static Stream<Arguments> currentRoutesAndTemplates() {
        return Stream.of(Route.values()).flatMap(route -> Stream.of(AnomalyPveTemplate.values())
            .map(template -> Arguments.of(route, template)));
    }

    @ParameterizedTest(name = "{0}, saved gathering -> actual {1}")
    @MethodSource("currentRoutesAndTemplates")
    void savedGatheringSurvivesRestartAndFinishesWithActualCurrentBattle(Route route, AnomalyPveTemplate template)
        throws Exception {
        final var fixture = fixture(route, template, true);
        final var before = permanentSnapshot(fixture);
        try (final var context = runtime(SkillFormulaVersion.SCALING_SKILLS_V3)) {
            final var service = context.getBean(AnomalyService.class);
            Assertions.assertTrue(AopUtils.isAopProxy(service));
            Assertions.assertInstanceOf(EventResult.AnomalyResult.GatheringStarted.class,
                service.processExpired(fixture.event()));
            final var state = service.findAnomaly(fixture.event().id()).orElseThrow();
            if (route == Route.SAFE) {
                Assertions.assertEquals(Anomaly.Safe.Phase.PVE_WAITING, ((Anomaly.Safe) state).phase());
                Assertions.assertEquals(template, ((Anomaly.Safe) state).template());
            } else {
                Assertions.assertEquals(1234, ((Anomaly.Dangerous.Searching) state).gvgRatingAtStart());
            }
            final var waiting = fullSnapshot(fixture);
            Assertions.assertInstanceOf(EventResult.AnomalyResult.NotDue.class,
                service.processExpired(fixture.event()), "An old gathering snapshot must respect the new deadline");
            Assertions.assertEquals(waiting, fullSnapshot(fixture));
            Assertions.assertEquals(0, count("event_battle_log", fixture));
        }
        Assertions.assertEquals(before, permanentSnapshot(fixture));
        jdbc.update("UPDATE launched_event SET end_date = ? WHERE id = ?",
            TimeUtils.moscowTime().minusSeconds(1), fixture.event().id());
        completeAndVerify(fixture, SkillFormulaVersion.SCALING_SKILLS_V3, "current-lifecycle");
    }

    static Stream<Arguments> historicalFormulaRoutes() {
        return Stream.of(Route.values()).flatMap(route -> Stream.of(SkillFormulaVersion.values())
            .map(version -> Arguments.of(route, version)));
    }

    @ParameterizedTest(name = "{0}, existing waiting/searching, formula={1}")
    @MethodSource("historicalFormulaRoutes")
    void existingWaitingAndSearchingStatesKeepExplicitHistoricalCombatRules(Route route, SkillFormulaVersion version)
        throws Exception {
        completeAndVerify(fixture(route, AnomalyPveTemplate.ASH_WIND, false), version, "historical-formula");
    }

    @ParameterizedTest
    @EnumSource(Route.class)
    void historicalJournalWithoutVersionFieldsRemainsReadableAndCannotBeReplayed(Route route) throws Exception {
        final var fixture = fixture(route, AnomalyPveTemplate.ASH_WIND, false);
        completeAndVerify(fixture, SkillFormulaVersion.LEGACY_SKILLS_V1, "historical-json-source");
        final var init = new LinkedHashMap<>(json.fromString(stored(fixture, "init"),
            new TypeReference<Map<String, Object>>() { }));
        init.remove("tempoVersion");
        @SuppressWarnings("unchecked")
        final var people = (Map<String, Map<String, Object>>) init.get("personagesById");
        for (final var person : people.values()) {
            @SuppressWarnings("unchecked")
            final var skills = (List<Map<String, Object>>) person.get("skills");
            skills.forEach(skill -> skill.remove("formulaVersion"));
        }
        // A representative old JSON shape, not a claim to have copied a production historical journal.
        jdbc.update("UPDATE event_battle_log SET init = ? WHERE launched_event_id = ?",
            json.mapToPostgresJson(init), fixture.event().id());
        final var before = fullSnapshot(fixture);
        try (final var restarted = runtime(SkillFormulaVersion.SCALING_SKILLS_V3)) {
            final var decoded = json.fromString(stored(fixture, "init"), BattleInitState.class);
            Assertions.assertEquals(BattleTempoVersion.BASELINE_V1, decoded.tempoVersion());
            final var skills = decoded.personagesById().values().stream().flatMap(person -> person.skills().stream()).toList();
            Assertions.assertFalse(skills.isEmpty());
            skills.forEach(skill -> Assertions.assertEquals(SkillFormulaVersion.LEGACY_SKILLS_V1, skill.formulaVersion()));
            Assertions.assertInstanceOf(EventResult.AnomalyResult.AlreadyFinal.class,
                restarted.getBean(AnomalyService.class).processExpired(fixture.event()));
            Mockito.verifyNoInteractions(restarted.getBean(EventBattleLogService.class));
        }
        Assertions.assertEquals(before, fullSnapshot(fixture));
        record("historical-json-defaults", Map.of("route", route, "unchanged", true,
            "init", json.fromString(stored(fixture, "init"), new TypeReference<Map<String, Object>>() { })));
    }

    private void completeAndVerify(Fixture fixture, SkillFormulaVersion version, String scenario) throws Exception {
        final var before = permanentSnapshot(fixture);
        final BattleResult battle;
        final EventResult.AnomalyResult.PveBattleFinished completed;
        try (final var context = runtime(version)) {
            final var service = context.getBean(AnomalyService.class);
            final var participants = context.getBean(PersonageEventService.class).getParticipants(fixture.event().id())
                .stream().map(participant -> participant.personage()).toList();
            final var resolved = context.getBean(EquipmentLoadoutService.class)
                .resolveCombatGear(participants, EventType.ANOMALY);
            participants.forEach(person -> {
                Assertions.assertEquals(Position.FRONT, person.position());
                Assertions.assertEquals(TargetingTactic.THREAT, person.targetingTactic());
                Assertions.assertFalse(person.effects().isEmpty());
                Assertions.assertEquals(Position.BACK, resolved.get(person.id()).battlePosition());
                Assertions.assertEquals(TargetingTactic.EXECUTIONER, resolved.get(person.id()).targetingTactic());
                Assertions.assertTrue(resolved.get(person.id()).items().stream().anyMatch(item -> item.object().code().equals("bow")));
                Assertions.assertFalse(resolved.get(person.id()).items().stream().anyMatch(item -> item.object().code().equals("sword")));
                Assertions.assertEquals(6, resolved.get(person.id()).items().stream()
                    .filter(item -> item.object().code().equals("bow")).findFirst().orElseThrow().enhanceLevel());
            });
            completed = (EventResult.AnomalyResult.PveBattleFinished) RandomUtils.withSeed(seed(fixture),
                () -> service.processExpired(fixture.event()));
            final var captured = ArgumentCaptor.forClass(BattleResult.class);
            Mockito.verify(context.getBean(EventBattleLogService.class)).save(Mockito.eq(fixture.event().id()), captured.capture());
            battle = captured.getValue();
            Assertions.assertEquals(!battle.firstWin(), completed.victory(), "Use the actual battle outcome, without a replacement flag");
            Assertions.assertTrue(battle.rounds() > 0 && battle.rounds() < 200);
            final var snapshots = battle.initState().personagesById().values();
            for (final var snapshot : snapshots) {
                snapshot.skills().forEach(skill -> Assertions.assertEquals(version, skill.formulaVersion()));
                if (snapshot.firstTeam()) {
                    Assertions.assertEquals(Set.of(fixture.template().attackType()),
                        snapshot.attacksByRange().getFirst().attack().keySet());
                    Assertions.assertEquals(Set.of(fixture.template().defenseType()), snapshot.defenses().keySet());
                } else {
                    final var gear = resolved.values().iterator().next();
                    final var expected = BattlePersonage.forCombat(gear.items().stream()
                        .map(item -> item.withoutStormEnhance()).toList(), gear.battlePosition(),
                        PersonageEffects.EMPTY, Optional.empty(), version);
                    Assertions.assertEquals(expected.maxHealth(), snapshot.health());
                    Assertions.assertEquals(expected.attacksByRange(), snapshot.attacksByRange());
                    Assertions.assertEquals(expected.defenses(), snapshot.defenses());
                    Assertions.assertEquals(Position.BACK, battle.initState().lines().get(snapshot.lineIndex()).position());
                    Assertions.assertEquals(TargetingTactic.EXECUTIONER, snapshot.targetingTactic());
                    Assertions.assertTrue(snapshot.items().stream().anyMatch(item -> item.code().equals("bow")));
                    Assertions.assertFalse(snapshot.items().stream().anyMatch(item -> item.code().equals("sword")));
                    final var selectedItem = snapshot.items().stream()
                        .filter(item -> item.code().equals("bow")).findFirst().orElseThrow();
                    Assertions.assertEquals(ItemRarity.LEGENDARY, selectedItem.rarity());
                    Assertions.assertEquals(Optional.of(ActiveEnum.BERSERK), selectedItem.skill());
                    final var skill = snapshot.skills().stream()
                        .filter(value -> value.code() == ActiveEnum.BERSERK).findFirst().orElseThrow();
                    final var savedBow = gear.items().stream()
                        .filter(item -> item.object().code().equals("bow")).findFirst().orElseThrow();
                    Assertions.assertEquals(2, savedBow.object().slots().size());
                    Assertions.assertEquals(8, skill.points(), "Legendary two-slot bow grants 4 points per occupied slot");
                    Assertions.assertEquals(savedBow.skillPoints(), skill.points());
                }
            }
            Assertions.assertEquals(tempo(version), battle.initState().tempoVersion());
        }
        final var reward = reward(fixture.route(), completed.victory());
        Assertions.assertEquals(reward, completed.reward());
        Assertions.assertEquals(completed.victory() ? EventStatus.SUCCESS.id() : EventStatus.FAILED.id(),
            jdbc.queryForObject("SELECT status_id FROM launched_event WHERE id = ?", Integer.class, fixture.event().id()));
        Assertions.assertEquals(1, count("event_battle_log", fixture));
        Assertions.assertEquals(fixture.members().size(), count("personage_raid_result", fixture));
        for (final var id : fixture.members()) {
            Assertions.assertEquals(INITIAL_MONEY + reward.money().value(), jdbc.queryForObject(
                "SELECT money FROM personage WHERE id = ?", Integer.class, id.value()));
            Assertions.assertEquals(INITIAL_SHARDS + reward.stormShards().value(), jdbc.queryForObject(
                "SELECT storm_shards FROM personage WHERE id = ?", Integer.class, id.value()));
            Assertions.assertEquals(reward.money().value(), jdbc.queryForObject(
                "SELECT reward FROM personage_raid_result WHERE launched_event_id = ? AND personage_id = ?",
                Integer.class, fixture.event().id(), id.value()));
            Assertions.assertEquals(reward.stormShards().value(), jdbc.queryForObject(
                "SELECT storm_shards FROM personage_raid_result WHERE launched_event_id = ? AND personage_id = ?",
                Integer.class, fixture.event().id(), id.value()));
        }
        Assertions.assertEquals(before, permanentSnapshot(fixture));
        final var committed = fullSnapshot(fixture);
        try (final var restarted = runtime(version)) {
            Assertions.assertEquals(battle.initState(), json.fromString(stored(fixture, "init"), BattleInitState.class));
            final var storedEvents = json.fromString(stored(fixture, "log"), new TypeReference<Map<String, Object>>() { });
            Assertions.assertEquals(json.fromString(json.mapToPostgresJson(battle.actionLog()).getValue(),
                new TypeReference<Map<String, Object>>() { }), storedEvents);
            Assertions.assertInstanceOf(EventResult.AnomalyResult.AlreadyFinal.class,
                restarted.getBean(AnomalyService.class).processExpired(fixture.event()));
            Mockito.verifyNoInteractions(restarted.getBean(EventBattleLogService.class));
        }
        Assertions.assertEquals(committed, fullSnapshot(fixture));
        record(scenario, Map.of("route", fixture.route(), "template", fixture.template(), "version", version,
            "size", fixture.members().size(), "seed", seed(fixture), "victory", completed.victory(),
            "rounds", battle.rounds(), "init", battle.initState(), "log", battle.actionLog(),
            "stats", battle.personageStats()));
    }

    private Fixture fixture(Route route, AnomalyPveTemplate template, boolean gathering) {
        final var group = GroupId.from(jdbc.queryForObject("""
            INSERT INTO pgroup (is_active, init_date, next_event_date, next_rumor_date,
                event_intervals_setting, time_zone_setting, name, is_hidden, settings, active_badge_id, raid_level)
            VALUES (true, localtimestamp, localtimestamp, localtimestamp, '[]', '+03:00',
                'Anomaly acceptance', false, '{}', (SELECT id FROM badge WHERE code = 'standard'), 1)
            RETURNING id
            """, Long.class));
        jdbc.update("INSERT INTO anomaly_rating (pgroup_id, rating) VALUES (?, 1234)", group.value());
        final var people = new PersonageDao(source(true), json, personageConfig());
        final var loadouts = new EquipmentLoadoutDao(source(true));
        final var members = IntStream.range(0, route == Route.SAFE ? 3 : 5).mapToObj(index -> {
            final var id = people.createDefault("Anomaly acceptance " + index);
            final var effects = new PersonageEffects(Map.of(PersonageEffectType.CONTRABAND_BUFF,
                new PersonageEffect(new Effect.Add(777, EffectCharacteristic.HEALTH), TimeUtils.moscowTime().plusHours(1))));
            jdbc.update("UPDATE personage SET member_pgroup_id = ?, storm_shards = ?, effects = ? WHERE id = ?",
                group.value(), INITIAL_SHARDS, json.mapToPostgresJson(effects), id.value());
            jdbc.update("""
                INSERT INTO personage_available_badge (personage_id, badge_id, is_active)
                VALUES (?, (SELECT id FROM badge WHERE code = 'standard'), true)
                """, id.value());
            jdbc.update("""
                INSERT INTO item (item_object_id, rarity, personage_id, is_equipped, enhance_level, enhance_revision)
                VALUES (?, ?, ?, true, 3, 11)
                """, swordId, ItemRarity.COMMON.ordinal(), id.value());
            final var selected = jdbc.queryForObject("""
                INSERT INTO item (item_object_id, item_modifier_id, rarity, personage_id,
                    is_equipped, enhance_level, enhance_revision)
                VALUES (?, ?, ?, ?, false, 6, 17) RETURNING id
                """, Long.class, bowId, modifierId, ItemRarity.LEGENDARY.ordinal(), id.value());
            final var loadoutId = loadouts.insert(id, "Anomaly acceptance", List.of(selected),
                Position.BACK, TargetingTactic.EXECUTIONER);
            loadouts.addDefaultEventType(loadoutId, EventType.ANOMALY);
            return id;
        }).toList();
        final var events = new LaunchedEventDao(source(true), json);
        final int eventId = jdbc.queryForObject("SELECT id FROM event WHERE code = 'anomaly-expedition'", Integer.class);
        final var now = TimeUtils.moscowTime();
        final var event = events.getById(events.save(eventId, now.minusHours(2), now.minusMinutes(1))).orElseThrow();
        jdbc.update("INSERT INTO launched_event_to_pgroup (launched_event_id, pgroup_id) VALUES (?, ?)", event.id(), group.value());
        final var participants = new PersonageEventDao(source(true), json);
        members.forEach(id -> participants.save(new AddPersonageToEventRequest(event.id(), id, Optional.empty(), 0)));
        final Anomaly state = route == Route.SAFE
            ? new Anomaly.Safe(event.id(), group, members.getFirst(), template,
                gathering ? Anomaly.Safe.Phase.GATHERING : Anomaly.Safe.Phase.PVE_WAITING)
            : gathering ? new Anomaly.Dangerous.Gathering(event.id(), group, members.getFirst())
                : new Anomaly.Dangerous.Searching(event.id(), group, members.getFirst(), 1234);
        new AnomalyPostgresDao(source(true), json).save(state);
        return new Fixture(route, template, group, members, event);
    }

    private AnnotationConfigApplicationContext runtime(SkillFormulaVersion version) {
        final var context = new AnnotationConfigApplicationContext();
        final var data = source(true);
        final var release = new EquipmentReleaseConfig();
        release.setCatalogVersion(EquipmentCatalogVersion.SCALING_V5);
        final var combat = new PlayerCombatConfig();
        combat.setVersion(version);
        combat.setTempoVersion(tempo(version));
        final var groups = Mockito.mock(GroupPersonageStorage.class);
        Mockito.when(groups.getPersonageMemberGroup(Mockito.any())).thenReturn(
            new PersonageMemberGroup(Optional.empty(), Optional.empty()));
        context.registerBean(DataSource.class, () -> data);
        context.registerBean(JsonUtils.class, () -> json);
        context.registerBean(PersonageConfig.class, AnomalyAcceptanceCompatibilityTest::personageConfig);
        context.registerBean(EventConfig.class, () -> new EventConfig(Duration.ofHours(1), 1));
        context.registerBean(AnomalyConfig.class, AnomalyAcceptanceCompatibilityTest::anomalyConfig);
        context.registerBean(PlayerCombatConfig.class, () -> combat);
        context.registerBean(EquipmentReleaseConfig.class, () -> release);
        context.registerBean(LockService.class, InMemoryLockService::new);
        context.registerBean(GroupPersonageStorage.class, () -> groups);
        context.registerBean(GroupPassiveEffectsService.class, () -> Mockito.mock(GroupPassiveEffectsService.class));
        context.registerBean(ItemModifierService.class, () -> Mockito.mock(ItemModifierService.class));
        context.registerBean(PersonageBadgeService.class, () -> Mockito.mock(PersonageBadgeService.class));
        context.registerBean(PowerDisplayService.class, () -> Mockito.mock(PowerDisplayService.class));
        context.registerBean(GetGroup.class, () -> Mockito.mock(GetGroup.class));
        context.registerBean(OutpostStorage.class, () -> Mockito.mock(OutpostStorage.class));
        context.registerBean(EventService.class, () -> Mockito.mock(EventService.class));
        context.registerBean(EventBattleLogService.class,
            () -> Mockito.spy(new EventBattleLogService(new EventBattleLogDao(data, json))));
        context.register(RuntimeConfiguration.class, PersonageDao.class, PersonageBattleResultDao.class,
            PersonageService.class, PersonageEventDao.class, PersonageEventService.class,
            LaunchedEventDao.class, LaunchedEventGroupDao.class, LaunchedEventService.class,
            AnomalyPostgresDao.class, AnomalyGvgPostgresDao.class, AnomalyBattleService.class, AnomalyService.class,
            ItemObjectDao.class, ItemModifierDao.class, ItemDao.class, ItemCatalogLifecycleDao.class,
            DefaultItemProvider.class, ItemService.class, EquipmentLoadoutDao.class, EquipmentLoadoutService.class);
        try {
            context.refresh();
            return context;
        } catch (RuntimeException failure) {
            context.close();
            throw failure;
        }
    }

    private Map<String, List<String>> permanentSnapshot(Fixture fixture) {
        final var read = externalJdbc();
        return Map.of("people", read.queryForList("""
                SELECT (to_jsonb(row) - 'money' - 'storm_shards')::text FROM personage row
                WHERE id IN (SELECT personage_id FROM personage_to_event WHERE launched_event_id = ?) ORDER BY id
                """, String.class, fixture.event().id()),
            "items", read.queryForList("""
                SELECT to_jsonb(row)::text FROM item row
                WHERE personage_id IN (SELECT personage_id FROM personage_to_event WHERE launched_event_id = ?) ORDER BY id
                """, String.class, fixture.event().id()),
            "loadouts", read.queryForList("""
                SELECT to_jsonb(row)::text FROM personage_equipment_loadout row
                WHERE personage_id IN (SELECT personage_id FROM personage_to_event WHERE launched_event_id = ?) ORDER BY id
                """, String.class, fixture.event().id()),
            "rating", read.queryForList("SELECT to_jsonb(row)::text FROM anomaly_rating row WHERE pgroup_id = ?",
                String.class, fixture.group().value()));
    }

    private Map<String, List<String>> fullSnapshot(Fixture fixture) {
        final var result = new LinkedHashMap<>(permanentSnapshot(fixture));
        for (final var table : List.of("launched_event", "anomaly", "event_battle_log", "personage_raid_result")) {
            final var id = table.equals("launched_event") ? "id" : "launched_event_id";
            result.put(table, externalJdbc().queryForList("SELECT to_jsonb(row)::text FROM " + table
                + " row WHERE " + id + " = ? ORDER BY to_jsonb(row)::text", String.class, fixture.event().id()));
        }
        result.put("wallets", externalJdbc().queryForList("""
            SELECT to_jsonb(row)::text FROM personage row
            WHERE id IN (SELECT personage_id FROM personage_to_event WHERE launched_event_id = ?) ORDER BY id
            """, String.class, fixture.event().id()));
        return result;
    }

    private String stored(Fixture fixture, String column) {
        return externalJdbc().queryForObject("SELECT " + column + "::text FROM event_battle_log WHERE launched_event_id = ?",
            String.class, fixture.event().id());
    }

    private int count(String table, Fixture fixture) {
        return externalJdbc().queryForObject("SELECT count(*) FROM " + table + " WHERE launched_event_id = ?",
            Integer.class, fixture.event().id());
    }

    private JdbcTemplate externalJdbc() {
        final var result = new JdbcTemplate(source(true));
        result.setQueryTimeout(10);
        return result;
    }

    private PGSimpleDataSource source(boolean scoped) {
        final var result = new PGSimpleDataSource();
        result.setUrl(required("SEEKER_ANOMALY_POSTGRES_TEST_URL"));
        result.setUser(required("SEEKER_ANOMALY_POSTGRES_TEST_USER"));
        result.setPassword(required("SEEKER_ANOMALY_POSTGRES_TEST_PASSWORD"));
        result.setConnectTimeout(5);
        result.setSocketTimeout(20);
        result.setOptions("-c statement_timeout=10000 -c lock_timeout=5000");
        if (scoped) {
            result.setCurrentSchema(schema);
        }
        return result;
    }

    private static String required(String name) {
        final var value = System.getenv(name);
        if (value == null || value.isBlank()) {
            throw new IllegalStateException("Explicit isolated database setting missing: " + name);
        }
        return value;
    }

    private void record(String scenario, Map<String, ?> details) throws IOException {
        final var output = System.getenv("SEEKER_ANOMALY_ACCEPTANCE_EVIDENCE");
        if (output != null && !output.isBlank()) {
            Files.writeString(Path.of(output), json.mapToPostgresJson(Map.of("scenario", scenario, "details", details)).getValue() + "\n",
                StandardOpenOption.CREATE, StandardOpenOption.APPEND);
        }
    }

    private static long seed(Fixture fixture) {
        return IntStream.range(0, 100_000)
            .filter(value -> RandomUtils.withSeed(value, AnomalyPveTemplate::random) == fixture.template())
            .findFirst().orElseThrow();
    }

    private static BattleTempoVersion tempo(SkillFormulaVersion version) {
        return version.isV2OrLater() ? BattleTempoVersion.ACCELERATED_V1 : BattleTempoVersion.BASELINE_V1;
    }

    private static PersonageConfig personageConfig() {
        return new PersonageConfig(Duration.ofHours(8), INITIAL_MONEY, 100);
    }

    private static AnomalyConfig anomalyConfig() {
        final var result = Mockito.mock(AnomalyConfig.class);
        Mockito.when(result.partySize()).thenReturn(5);
        Mockito.when(result.gatheringDuration()).thenReturn(Duration.ofMinutes(10));
        Mockito.when(result.safePveDuration()).thenReturn(Duration.ofMinutes(5));
        Mockito.when(result.dangerousSearchDuration()).thenReturn(Duration.ofMinutes(30));
        Mockito.when(result.initialRating()).thenReturn(1000);
        Mockito.when(result.eloK()).thenReturn(32);
        Mockito.when(result.pveWinReward()).thenReturn(reward(Route.SAFE, true));
        Mockito.when(result.pveLoseReward()).thenReturn(reward(Route.SAFE, false));
        Mockito.when(result.gvgFallbackWinReward()).thenReturn(reward(Route.FALLBACK, true));
        Mockito.when(result.gvgFallbackLoseReward()).thenReturn(reward(Route.FALLBACK, false));
        return result;
    }

    private static AnomalyReward reward(Route route, boolean victory) {
        return route == Route.SAFE ? AnomalyReward.of(victory ? 10 : 5, victory ? 2 : 1)
            : AnomalyReward.of(victory ? 20 : 15, victory ? 5 : 3);
    }

    enum Route { SAFE, FALLBACK }

    private record Fixture(Route route, AnomalyPveTemplate template, GroupId group,
                           List<PersonageId> members, LaunchedEvent event) { }

    @Configuration(proxyBeanMethods = false)
    @EnableTransactionManagement(proxyTargetClass = true)
    static class RuntimeConfiguration {
        @Bean
        PlatformTransactionManager transactionManager(DataSource source) {
            final var result = new DataSourceTransactionManager(source);
            result.setDefaultTimeout(20);
            return result;
        }
    }
}
