package ru.homyakin.seeker.game.battle;

import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import ru.homyakin.seeker.game.event.raid.models.RaidType;

/** Selection only: no opponents, battle processing, application startup, database or calendar assumptions. */
class Step20RaidIncomeStudyTest {
    @Test
    void selectionHasExactly132AcceptedConditionsAnd264MirrorContexts() {
        final var samples = Step20RaidIncomeStudy.cases();
        Assertions.assertEquals(132, samples.size());
        Assertions.assertEquals(264, samples.size() * List.of(false, true).size());
        Assertions.assertEquals(132, samples.stream().map(Step20RaidIncomeStudy.Sample::cell).distinct().count());
        Assertions.assertEquals(Map.of("WOLFPACK", 33L, "ZOMBIE_HORDE", 33L,
            "MYCONID_COLONY", 33L, "MAGGEESE_FLOCK", 33L), samples.stream().collect(
                Collectors.groupingBy(sample -> sample.cell().encounter(), Collectors.counting())));
        for (int index = 0; index < samples.size(); index++) {
            final var sample = samples.get(index);
            Assertions.assertEquals(index + 1, sample.caseId());
            Assertions.assertEquals(10, sample.cell().raidLevel());
            Assertions.assertEquals("MAIN", sample.cell().style());
            Assertions.assertFalse(sample.cell().effects());
            Assertions.assertEquals(sample.cell().size(), sample.members().size());
        }
    }

    @Test
    void everySelectedMemberAndSeedComesFromTheAcceptedFinalRunWithoutCorrectionSearch() {
        final var first = Step172RaidCalibrationStudy.cases(Step172RaidCalibrationStudy.Phase.FINAL);
        final var zombie = Step172ZombieConfirmationStudy.cases(Step172ZombieConfirmationStudy.Phase.FINAL);
        for (final var sample : Step20RaidIncomeStudy.cases()) {
            if (sample.cell().encounter().equals(RaidType.ZOMBIE_HORDE.name())) {
                final var source = zombie.get(sample.referenceCaseId() - 1);
                Assertions.assertEquals(Step20RaidIncomeStudy.ZOMBIE_FINAL, sample.referenceRun());
                Assertions.assertEquals("A_MAIN", source.family());
                Assertions.assertEquals(source.cell(), sample.cell());
                Assertions.assertEquals(source.members(), sample.members());
                Assertions.assertEquals(Step172ZombieConfirmationStudy.generationSeed(source, 0), sample.generationSeed());
                Assertions.assertEquals(Step172ZombieConfirmationStudy.battleSeed(source, 0), sample.battleSeed());
            } else {
                final var source = first.get(sample.referenceCaseId() - 1);
                Assertions.assertEquals(Step20RaidIncomeStudy.FIRST_FINAL, sample.referenceRun());
                Assertions.assertEquals("A_MAIN", source.family());
                Assertions.assertEquals(source.cell(), sample.cell());
                Assertions.assertEquals(source.members(), sample.members());
                Assertions.assertEquals(Step172RaidCalibrationStudy.generationSeed(source, 0), sample.generationSeed());
                Assertions.assertEquals(Step172RaidCalibrationStudy.battleSeed(source, 0), sample.battleSeed());
            }
        }
    }
}
