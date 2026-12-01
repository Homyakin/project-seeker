package ru.homyakin.seeker.game.battle;

import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

class DamageScaleTest {
    @ParameterizedTest
    @CsvSource({"0, 0", "1, 2", "2, 4", "3, 5", "4, 7", "101, 177", "102, 179"})
    void packetsUseExactSevenQuartersWithHalfUpRounding(int damage, int expected) {
        Assertions.assertEquals(expected, CombatRules.scaleDamage(damage));
    }

    @Test
    void targetingDamageMultiplierIsSevenQuarters() {
        Assertions.assertEquals(1.75, CombatRules.DAMAGE_MULTIPLIER);
    }

    @ParameterizedTest
    @ValueSource(ints = {-1, Integer.MIN_VALUE})
    void negativeDamageKeepsItsExistingRejection(int damage) {
        Assertions.assertThrows(IllegalArgumentException.class, () -> CombatRules.scaleDamage(damage));
    }
}
