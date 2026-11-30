package ru.homyakin.seeker.game.battle;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.List;
import java.util.Map;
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

    @Test
    void oldSnapshotTempoLabelsAreIgnoredAndNeverWritten() throws Exception {
        final var mapper = new ObjectMapper();
        final var snapshot = new BattleInitState(List.of(), Map.of());
        for (final var json : List.of(
            "{\"lines\":[],\"personagesById\":{}}",
            "{\"lines\":[],\"personagesById\":{},\"tempoVersion\":null}",
            "{\"lines\":[],\"personagesById\":{},\"tempoVersion\":\"BASELINE_V1\"}",
            "{\"lines\":[],\"personagesById\":{},\"tempoVersion\":\"ACCELERATED_V1\"}"
        )) {
            Assertions.assertEquals(snapshot, mapper.readValue(json, BattleInitState.class));
        }
        Assertions.assertFalse(mapper.readTree(mapper.writeValueAsString(snapshot)).has("tempoVersion"));
    }
}
