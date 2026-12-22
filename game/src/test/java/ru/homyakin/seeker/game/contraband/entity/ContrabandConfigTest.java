package ru.homyakin.seeker.game.contraband.entity;

import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

class ContrabandConfigTest {
    @Test
    void onlyEpicContrabandDropsAtEveryRaidLevel() {
        final var config = new ContrabandConfig();
        for (int level = 1; level <= 50; level++) {
            Assertions.assertEquals(ContrabandTier.EPIC, config.tierForRaidLevel(level), "Raid level " + level);
        }
    }
}
