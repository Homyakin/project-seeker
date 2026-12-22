package ru.homyakin.seeker.game.event.anomaly;

import java.time.Duration;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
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
import org.junit.jupiter.params.provider.EnumSource;
import org.postgresql.ds.PGSimpleDataSource;
import org.springframework.aop.support.AopUtils;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.EnableTransactionManagement;
import ru.homyakin.seeker.common.models.GroupId;
import ru.homyakin.seeker.game.event.anomaly.entity.Anomaly;
import ru.homyakin.seeker.game.event.anomaly.entity.AnomalyPersonageParams;
import ru.homyakin.seeker.game.event.anomaly.infra.database.AnomalyPostgresDao;
import ru.homyakin.seeker.game.event.models.EventStatus;
import ru.homyakin.seeker.game.personage.PersonageConfig;
import ru.homyakin.seeker.game.personage.PersonageDao;
import ru.homyakin.seeker.game.personage.event.AddPersonageToEventRequest;
import ru.homyakin.seeker.game.personage.event.PersonageEventDao;
import ru.homyakin.seeker.game.personage.models.PersonageId;
import ru.homyakin.seeker.utils.JsonUtils;

/** Real migrations and separate physical connections; the database must be explicitly supplied. */
@EnabledIfEnvironmentVariable(named = "SEEKER_ANOMALY_POSTGRES_TEST_URL", matches = ".+")
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@Timeout(30)
class AnomalyMergeCompletionPostgresIntegrationTest {
    private String schema;
    private PGSimpleDataSource adminSource;
    private PGSimpleDataSource source;
    private JdbcTemplate jdbc;

    @BeforeAll
    void setUp() throws Exception {
        schema = "anomaly_merge_194_" + UUID.randomUUID().toString().replace("-", "");
        adminSource = source(false);
        new JdbcTemplate(adminSource).execute("CREATE SCHEMA " + schema);
        source = source(true);
        jdbc = new JdbcTemplate(source);
        try (final var connection = source.getConnection()) {
            final var database = DatabaseFactory.getInstance().findCorrectDatabaseImplementation(new JdbcConnection(connection));
            database.setDefaultSchemaName(schema);
            try (final var migration = new Liquibase(
                "migrations/main-changelog.xml", new ClassLoaderResourceAccessor(), database
            )) {
                migration.update(new Contexts(), new LabelExpression());
            }
        }
        jdbc.update("INSERT INTO badge (code, locale) VALUES ('standard', '{}'::jsonb) ON CONFLICT DO NOTHING");
    }

    @AfterAll
    void tearDown() {
        if (adminSource != null && schema != null) {
            new JdbcTemplate(adminSource).execute("DROP SCHEMA IF EXISTS " + schema + " CASCADE");
        }
    }

    @ParameterizedTest
    @EnumSource(value = EventStatus.class, names = "LAUNCHED", mode = EnumSource.Mode.EXCLUDE)
    void rejectsACompletedGuestWithoutChangingTheHost(EventStatus finalStatus) {
        final var pair = pair();
        jdbc.update("UPDATE launched_event SET status_id = ? WHERE id = ?", finalStatus.id(), pair.guest().launchedEventId());
        final var before = snapshot(pair);

        try (final var context = runtime()) {
            Assertions.assertFalse(dao(context).tryMergeSearchingInto(pair.accepted(), pair.guest().launchedEventId()));
        }

        Assertions.assertEquals(before, snapshot(pair));
    }

    @Test
    void successfulMergeAndItsReplayPreserveExistingParticipantTransfer() {
        final var pair = pair();
        try (final var context = runtime()) {
            Assertions.assertTrue(dao(context).tryMergeSearchingInto(pair.accepted(), pair.guest().launchedEventId()));
        }
        final var merged = snapshot(pair);
        try (final var restarted = runtime()) {
            Assertions.assertFalse(dao(restarted).tryMergeSearchingInto(pair.accepted(), pair.guest().launchedEventId()));
        }
        Assertions.assertEquals(merged, snapshot(pair));
        Assertions.assertEquals(EventStatus.LAUNCHED.id(), status(pair.host()));
        Assertions.assertEquals(EventStatus.CANCELED.id(), status(pair.guest()));
        Assertions.assertEquals(2, jdbc.queryForObject("""
            SELECT count(*) FROM personage_to_event WHERE launched_event_id = ?
            """, Integer.class, pair.host().launchedEventId()));
        Assertions.assertEquals(2, jdbc.queryForObject("""
            SELECT count(*) FROM launched_event_to_pgroup WHERE launched_event_id = ?
            """, Integer.class, pair.host().launchedEventId()));
    }

    @Test
    void expiredGatheringLeavesBothLimitsAvailableForAnotherAttempt() {
        final var day = LocalDate.of(2026, 12, 1);
        final var expired = searching();
        final var dao = new AnomalyPostgresDao(source, new JsonUtils());
        dao.update(new Anomaly.Dangerous.Gathering(expired.launchedEventId(), expired.groupId(), expired.ownerPersonageId()));
        jdbc.update("UPDATE launched_event SET start_date = ? WHERE id = ?", day.atStartOfDay(), expired.launchedEventId());
        Assertions.assertEquals(1, dao.countStartsOnDate(expired.groupId(), day));

        jdbc.update("UPDATE launched_event SET status_id = ? WHERE id = ?", EventStatus.EXPIRED.id(), expired.launchedEventId());

        Assertions.assertEquals(0, dao.countStartsOnDate(expired.groupId(), day));
        Assertions.assertFalse(dao.hasActiveAnomaly(expired.groupId()));
        Assertions.assertFalse(dao.hasParticipatedOnDate(expired.ownerPersonageId(), day));
    }

    @Test
    void completedExpeditionsCountForBothLimitsRegardlessOfOutcome() {
        final var day = LocalDate.of(2026, 12, 1);
        final var failed = searching();
        final var successful = searching(failed.groupId());
        final var dao = new AnomalyPostgresDao(source, new JsonUtils());
        jdbc.update("UPDATE launched_event SET start_date = ?, status_id = ? WHERE id = ?",
            day.atStartOfDay(), EventStatus.FAILED.id(), failed.launchedEventId());
        jdbc.update("UPDATE launched_event SET start_date = ?, status_id = ? WHERE id = ?",
            day.atTime(23, 59), EventStatus.SUCCESS.id(), successful.launchedEventId());

        Assertions.assertEquals(2, dao.countStartsOnDate(failed.groupId(), day));
        Assertions.assertEquals(0, dao.countStartsOnDate(failed.groupId(), day.plusDays(1)));
        Assertions.assertTrue(dao.hasParticipatedOnDate(failed.ownerPersonageId(), day));
        Assertions.assertFalse(dao.hasParticipatedOnDate(failed.ownerPersonageId(), day.plusDays(1)));
        Assertions.assertTrue(dao.hasParticipatedOnDate(successful.ownerPersonageId(), day));
    }

    @Test
    void mergeAcrossMidnightKeepsGuestParticipationAndGroupStartsOnTheirOwnDates() {
        final var pair = pair();
        final var hostDay = LocalDate.of(2026, 12, 1);
        final var guestDay = hostDay.plusDays(1);
        final var hostId = pair.host().launchedEventId();
        final var guestId = pair.guest().launchedEventId();
        jdbc.update("UPDATE launched_event SET start_date = ? WHERE id = ?", hostDay.atTime(23, 59), hostId);
        jdbc.update("UPDATE launched_event SET start_date = ? WHERE id = ?", guestDay.atStartOfDay(), guestId);
        final var guest = createPersonage();
        final var participants = new PersonageEventDao(source, new JsonUtils());
        final var params = new AnomalyPersonageParams(guestDay);
        participants.save(new AddPersonageToEventRequest(guestId, guest, Optional.of(params), 0));

        try (final var context = runtime()) {
            final var dao = dao(context);
            Assertions.assertTrue(dao.tryMergeSearchingInto(pair.accepted(), guestId));
            jdbc.update("UPDATE launched_event SET status_id = ? WHERE id = ?", EventStatus.SUCCESS.id(), hostId);

            Assertions.assertEquals(1, dao.countStartsOnDate(pair.host().groupId(), hostDay));
            Assertions.assertEquals(1, dao.countStartsOnDate(pair.guest().groupId(), guestDay));
            Assertions.assertEquals(0, dao.countStartsOnDate(pair.guest().groupId(), hostDay));
            Assertions.assertEquals(Optional.of(params), participants.getPersonageParamsByLaunchedEvent(hostId).get(guest));
            Assertions.assertTrue(dao.hasParticipatedOnDate(guest, guestDay));
            Assertions.assertFalse(dao.hasParticipatedOnDate(guest, hostDay));
        }
    }

    private Pair pair() {
        final var host = searching();
        final var guest = searching();
        return new Pair(host, guest, host.matchWith(guest.groupId(), guest.ownerPersonageId(), guest.launchedEventId()));
    }

    private Anomaly.Dangerous.Searching searching() {
        final var groupId = jdbc.queryForObject("""
            INSERT INTO pgroup (is_active, init_date, next_event_date, next_rumor_date,
                event_intervals_setting, time_zone_setting, name, active_badge_id)
            VALUES (true, now(), now(), now(), '{}'::json, '+03:00', 'Merge test',
                (SELECT id FROM badge WHERE code = 'standard')) RETURNING id
            """, Long.class);
        return searching(GroupId.from(groupId));
    }

    private PersonageId createPersonage() {
        return new PersonageDao(
            source, new JsonUtils(), new PersonageConfig(Duration.ofHours(8), 200, 5)
        ).createDefault("Anomaly Merge");
    }

    private Anomaly.Dangerous.Searching searching(GroupId groupId) {
        final var owner = createPersonage();
        final var eventId = jdbc.queryForObject("""
            INSERT INTO launched_event (event_id, start_date, end_date, status_id)
            SELECT id, now() - interval '1 hour', now() - interval '1 minute', ?
            FROM event WHERE code = 'anomaly-expedition' RETURNING id
            """, Long.class, EventStatus.LAUNCHED.id());
        jdbc.update("INSERT INTO personage_to_event (personage_id, launched_event_id) VALUES (?, ?)", owner.value(), eventId);
        jdbc.update("INSERT INTO launched_event_to_pgroup (launched_event_id, pgroup_id) VALUES (?, ?)", eventId, groupId.value());
        final var searching = new Anomaly.Dangerous.Searching(eventId, groupId, owner, 1000);
        new AnomalyPostgresDao(source, new JsonUtils()).save(searching);
        return searching;
    }

    private List<List<Map<String, Object>>> snapshot(Pair pair) {
        return List.of(
            jdbc.queryForList("SELECT * FROM anomaly WHERE launched_event_id IN (?, ?) ORDER BY launched_event_id",
                pair.host().launchedEventId(), pair.guest().launchedEventId()),
            jdbc.queryForList("SELECT * FROM launched_event WHERE id IN (?, ?) ORDER BY id",
                pair.host().launchedEventId(), pair.guest().launchedEventId()),
            jdbc.queryForList("SELECT * FROM personage_to_event WHERE personage_id IN (?, ?) ORDER BY personage_id",
                pair.host().ownerPersonageId().value(), pair.guest().ownerPersonageId().value()),
            jdbc.queryForList("SELECT * FROM launched_event_to_pgroup WHERE pgroup_id IN (?, ?) ORDER BY pgroup_id",
                pair.host().groupId().value(), pair.guest().groupId().value())
        );
    }

    private int status(Anomaly.Dangerous.Searching searching) {
        return jdbc.queryForObject("SELECT status_id FROM launched_event WHERE id = ?", Integer.class, searching.launchedEventId());
    }

    private AnnotationConfigApplicationContext runtime() {
        final var context = new AnnotationConfigApplicationContext();
        context.registerBean(DataSource.class, () -> source(true));
        context.register(RuntimeConfiguration.class);
        context.refresh();
        Assertions.assertTrue(AopUtils.isAopProxy(dao(context)));
        return context;
    }

    private static AnomalyPostgresDao dao(AnnotationConfigApplicationContext context) {
        return context.getBean(AnomalyPostgresDao.class);
    }

    private PGSimpleDataSource source(boolean useSchema) {
        final var dataSource = new PGSimpleDataSource();
        dataSource.setUrl(System.getenv("SEEKER_ANOMALY_POSTGRES_TEST_URL"));
        dataSource.setUser(System.getenv("SEEKER_ANOMALY_POSTGRES_TEST_USER"));
        dataSource.setPassword(System.getenv("SEEKER_ANOMALY_POSTGRES_TEST_PASSWORD"));
        dataSource.setConnectTimeout(5);
        dataSource.setSocketTimeout(20);
        dataSource.setOptions("-c lock_timeout=5000 -c statement_timeout=15000");
        if (useSchema) {
            dataSource.setCurrentSchema(schema);
        }
        dataSource.setApplicationName("anomaly_merge_194_" + UUID.randomUUID());
        return dataSource;
    }

    private record Pair(
        Anomaly.Dangerous.Searching host,
        Anomaly.Dangerous.Searching guest,
        Anomaly.Dangerous.Accepted accepted
    ) {
    }

    @Configuration(proxyBeanMethods = false)
    @EnableTransactionManagement(proxyTargetClass = true)
    @Import(AnomalyPostgresDao.class)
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
