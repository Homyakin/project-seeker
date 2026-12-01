package ru.homyakin.seeker.game.battle.skill.scaling;

import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import ru.homyakin.seeker.game.battle.skill.scaling.ScalingCooldowns.CooldownSchedule;

class ScalingCooldownsTest {
    @ParameterizedTest
    @CsvSource({"1", "2", "3", "4", "5", "6", "7", "8", "9", "2147483647"})
    void mapsEveryPositiveHitAndRunRankToEightCompletedOwnTurns(int points) {
        assertSchedule(
            ScalingCooldowns.hitAndRun(points).orElseThrow(),
            8,
            8
        );
    }

    @ParameterizedTest
    @CsvSource({"-2147483648", "-1", "0"})
    void nonPositiveHitAndRunPointsHaveNoSchedule(int points) {
        Assertions.assertTrue(ScalingCooldowns.hitAndRun(points).isEmpty());
    }

    @ParameterizedTest
    @CsvSource({
        "1, 7, 7",
        "2, 6, 6",
        "3, 5, 6",
        "4, 5, 5",
        "5, 4, 5",
        "6, 4, 4",
        "7, 3, 4",
        "8, 3, 3",
        "9, 3, 3",
    })
    void mapsGuardAndPenetrationCooldowns(int points, int first, int second) {
        assertSchedule(ScalingCooldowns.guardOrPenetration(points).orElseThrow(), first, second);
    }

    @Test
    void zeroPointsHaveNoCooldownSchedule() {
        Assertions.assertTrue(ScalingCooldowns.hitAndRun(0).isEmpty());
        Assertions.assertTrue(ScalingCooldowns.guardOrPenetration(0).isEmpty());
        Assertions.assertTrue(ScalingCooldowns.guardOrPenetration(-1).isEmpty());
    }

    private static void assertSchedule(CooldownSchedule schedule, int first, int second) {
        Assertions.assertEquals(first, schedule.firstCooldown());
        Assertions.assertEquals(second, schedule.secondCooldown());
        Assertions.assertEquals(first != second, schedule.alternates());
    }
}
