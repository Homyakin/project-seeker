package ru.homyakin.seeker.game.battle;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import ru.homyakin.seeker.game.battle.skill.active_impl.ActiveEnum;
import ru.homyakin.seeker.game.item.catalog.EquipmentCatalogLoader;
import ru.homyakin.seeker.game.item.models.Item;
import ru.homyakin.seeker.game.item.models.ItemRarity;
import ru.homyakin.seeker.game.event.launched.RaidParams;
import ru.homyakin.seeker.game.event.models.EventStatus;
import ru.homyakin.seeker.game.event.raid.generator.RaidGenerator;
import ru.homyakin.seeker.game.event.raid.models.LaunchedRaidEvent;
import ru.homyakin.seeker.game.event.raid.models.RaidType;
import ru.homyakin.seeker.utils.RandomUtils;

class BattleDeterminismTest {
    @Test
    void sameSeedReplaysNpcVariantsAndCompleteBattle() {
        final var first = simulate(4_242_424_242L);
        final var second = simulate(4_242_424_242L);

        Assertions.assertEquals(first, second);
    }

    @Test
    void diagnosticTraceIsOptInAndDoesNotChangeTheBattle() {
        final var plain = simulateResult(4_242_424_242L, false);
        final var traced = simulateResult(4_242_424_242L, true);

        Assertions.assertAll(
            () -> Assertions.assertTrue(plain.actionLog().traceEvents().isEmpty()),
            () -> Assertions.assertFalse(traced.actionLog().traceEvents().isEmpty()),
            () -> Assertions.assertEquals(snapshot(plain), snapshot(traced))
        );
    }

    @ParameterizedTest
    @CsvSource({"1, false", "42, false", "4242424242, false", "1, true", "42, true", "4242424242, true"})
    void diagnosticTraceDoesNotChangeScalingSkillBattles(long seed, boolean mobileEnemies) {
        final var plain = simulateSkillBattle(seed, mobileEnemies, false);
        final var traced = simulateSkillBattle(seed, mobileEnemies, true);

        Assertions.assertAll(
            () -> Assertions.assertTrue(plain.actionLog().traceEvents().isEmpty()),
            () -> Assertions.assertTrue(traced.actionLog().traceEvents().stream()
                .filter(BattleTraceEvent.NormalAttackAttempt.class::isInstance)
                .map(BattleTraceEvent.NormalAttackAttempt.class::cast)
                .anyMatch(BattleTraceEvent.NormalAttackAttempt::discharge)),
            () -> Assertions.assertEquals(snapshot(plain), snapshot(traced))
        );
    }

    private static BattleSnapshot simulate(long seed) {
        return snapshot(simulateResult(seed, false));
    }

    private static BattleResult simulateResult(long seed, boolean traceEnabled) {
        return RandomUtils.withSeed(seed, () -> {
            final var players = List.of(
                participant(Position.FRONT, List.of("rapier", "dirk", "breastplate", "leather_chausses", "boots", "leather_helm", "leather_gloves")),
                participant(Position.BACK, List.of("battle_staff", "wizard_robe", "arcane_chausses", "arcane_boots", "circlet", "arcane_gloves")),
                participant(Position.FRONT, List.of("mace", "shield", "cuirass", "greaves", "sabatons", "great_helm", "gauntlets"))
            );
            final var enemies = new RaidGenerator().generate(
                RaidType.ZOMBIE_HORDE,
                raidEvent(10),
                players
            );
            return new Battle(new DefaultBattleRandom(), traceEnabled).process(players, enemies);
        });
    }

    private static BattleResult simulateSkillBattle(long seed, boolean mobileEnemies, boolean traceEnabled) {
        return RandomUtils.withSeed(seed, () -> {
            final var fighters = List.of("rapier", "dirk", "breastplate", "leather_chausses", "boots", "leather_helm", "leather_gloves");
            final var casters = List.of("battle_staff", "wizard_robe", "arcane_chausses", "arcane_boots", "circlet", "arcane_gloves");
            final var guards = List.of("mace", "shield", "cuirass", "greaves", "sabatons", "great_helm", "gauntlets");
            final var first = List.of(
                skilledParticipant(Position.FRONT, fighters, Map.of(ActiveEnum.ACCUMULATION, 4, ActiveEnum.HIT_AND_RUN, 4)),
                skilledParticipant(Position.BACK, casters, Map.of(ActiveEnum.PENETRATION, 8)),
                skilledParticipant(Position.FRONT, guards, Map.of(ActiveEnum.GUARD, 4, ActiveEnum.TEMPO_BREAK, 4))
            );
            final var second = List.of(
                skilledParticipant(Position.FRONT, fighters, Map.of(mobileEnemies ? ActiveEnum.HIT_AND_RUN : ActiveEnum.ACCUMULATION, 8)),
                skilledParticipant(Position.BACK, casters, Map.of(mobileEnemies ? ActiveEnum.TEMPO_BREAK : ActiveEnum.PENETRATION, 8)),
                skilledParticipant(Position.FRONT, guards, Map.of(ActiveEnum.GUARD, 8))
            );
            return new Battle(new DefaultBattleRandom(), traceEnabled).process(first, second);
        });
    }

    private static BattleSnapshot snapshot(BattleResult result) {
        return new BattleSnapshot(
            result.initState(),
            List.copyOf(result.actionLog().events()),
            result.rounds(),
            result.firstWin(),
            Map.copyOf(result.personageStats())
        );
    }

    private static BattlePersonage participant(Position position, List<String> codes) {
        return new BattlePersonage(items(codes), position);
    }

    private static BattlePersonage skilledParticipant(
        Position position,
        List<String> codes,
        Map<ActiveEnum, Integer> skills
    ) {
        return BattlePersonage.forCombat(items(codes), position, skills);
    }

    private static List<Item> items(List<String> codes) {
        final var catalog = EquipmentCatalogLoader.load();
        return codes.stream().map(code -> {
            final var object = catalog.itemObjects().stream().filter(value -> value.code().equals(code))
                .findFirst().orElseThrow();
            return new Item(object, Optional.empty(), ItemRarity.LEGENDARY);
        }).toList();
    }

    private static LaunchedRaidEvent raidEvent(int difficulty) {
        final var start = LocalDateTime.of(2026, 1, 1, 0, 0);
        return new LaunchedRaidEvent(
            1L,
            1,
            start,
            start.plusHours(1),
            EventStatus.LAUNCHED,
            new RaidParams(difficulty, 0)
        );
    }

    private record BattleSnapshot(
        BattleInitState initState,
        List<BattleEvent> events,
        int rounds,
        boolean firstWin,
        Map<UUID, BattlePersonageStats> personageStats
    ) {
    }
}
