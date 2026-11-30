package ru.homyakin.seeker.game.battle;

import java.math.BigDecimal;
import java.util.Set;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import ru.homyakin.seeker.game.item.storm.StormEnhanceConfig;
import ru.homyakin.seeker.game.personage.models.PersonageSlot;

class Step20EconomyStudyTest {
    private static final Set<PersonageSlot> CHEAP = Set.of(PersonageSlot.SHOES);

    @Test
    void zeroTargetHasNoCostsAndFirstSuccessIsCertain() {
        final var config = new StormEnhanceConfig();
        Assertions.assertEquals(BigDecimal.ZERO, Step20EconomyStudy.expected(config, CHEAP, 0).attempts());
        Assertions.assertEquals(BigDecimal.ZERO, Step20EconomyStudy.expected(config, CHEAP, 0).stormShards());
        Assertions.assertEquals(1, Step20EconomyStudy.expected(config, CHEAP, 1).attempts().doubleValue());
        Assertions.assertEquals(10, Step20EconomyStudy.expected(config, CHEAP, 1).stormShards().doubleValue());
    }

    @Test
    void publishedConfigAndCheckpointExpectationsStayUnchanged() throws Exception {
        final var config = Step20EconomyStudy.storm(Step20EconomyStudy.properties());
        Assertions.assertEquals(75, config.maxPriceSupportedStateLevel());
        Assertions.assertEquals(9.40018, Step20EconomyStudy.expected(config, CHEAP, 6).attempts().doubleValue(),
            0.00001);
        Assertions.assertEquals(196.29, Step20EconomyStudy.expected(config, CHEAP, 6).stormShards().doubleValue(),
            0.01);
        Assertions.assertEquals(2586.72, Step20EconomyStudy.expected(config, CHEAP, 10).stormShards().doubleValue(),
            0.01);
        Assertions.assertEquals(8.34142e14,
            Step20EconomyStudy.expected(config, CHEAP, 20).attempts().doubleValue(), 1e9);
    }

    @Test
    void costsAreNotAttemptsTimesLastPriceOrSyntheticWholeSet() {
        final var config = new StormEnhanceConfig();
        final var result = Step20EconomyStudy.expected(config, CHEAP, 6);
        Assertions.assertNotEquals(result.stormShards().doubleValue(),
            result.attempts().doubleValue() * config.costForLevel(5, CHEAP).value());
        var wholeSet = BigDecimal.ZERO;
        for (final var slot : PersonageSlot.values()) {
            wholeSet = wholeSet.add(Step20EconomyStudy.expected(config, Set.of(slot), 6).stormShards());
        }
        Assertions.assertEquals(2436.04, wholeSet.doubleValue(), 0.01);
        Assertions.assertNotEquals(wholeSet,
            Step20EconomyStudy.expected(config,
                Step20EconomyStudy.slotGroups().get("SYNTHETIC_ALL_SLOTS_FOR_NUMERIC_GUARD_ONLY"), 6)
                .stormShards());
    }

    @Test
    void targetsOutsideNumericDomainAreRejected() {
        final var config = new StormEnhanceConfig();
        Assertions.assertThrows(IllegalArgumentException.class,
            () -> Step20EconomyStudy.expected(config, CHEAP, -1));
        Assertions.assertThrows(IllegalArgumentException.class,
            () -> Step20EconomyStudy.expected(config, CHEAP, 76));
    }
}
