package ru.homyakin.seeker.game.battle.skill.scaling;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import ru.homyakin.seeker.game.battle.BattleSkillInitSnapshot;
import ru.homyakin.seeker.game.battle.skill.SkillType;
import ru.homyakin.seeker.game.battle.skill.active_impl.ActiveEnum;

class BattleSkillSnapshotJsonTest {
    @Test
    void oldSnapshotWithoutAFormulaLabelDescribesAFixedAbility() throws Exception {
        final var snapshot = new ObjectMapper().readValue(
            "{\"code\":\"BERSERK\",\"points\":4}", BattleSkillInitSnapshot.class
        );

        Assertions.assertEquals(SkillType.FIXED, snapshot.type());
        Assertions.assertEquals(snapshot, new BattleSkillInitSnapshot(ActiveEnum.BERSERK, 4));
    }

    @ParameterizedTest
    @CsvSource({
        "LEGACY_SKILLS_V1, FIXED",
        "SCALING_SKILLS_V1, PROPORTIONAL",
        "SCALING_SKILLS_V2, PROPORTIONAL",
        "SCALING_SKILLS_V3, PROPORTIONAL",
    })
    void oldLabelsAreReadOnlyInputMetadata(String oldLabel, SkillType expected) throws Exception {
        final var mapper = new ObjectMapper();
        final var snapshot = mapper.readValue(
            "{\"code\":\"BERSERK\",\"points\":4,\"formulaVersion\":\"" + oldLabel + "\"}",
            BattleSkillInitSnapshot.class
        );

        Assertions.assertEquals(expected, snapshot.type());
        Assertions.assertFalse(mapper.readTree(mapper.writeValueAsString(snapshot)).has("formulaVersion"));
    }

    @ParameterizedTest
    @EnumSource(SkillType.class)
    void abilityTypeRoundTripsWithoutSelectingAnOldFormula(SkillType type) throws Exception {
        final var mapper = new ObjectMapper();
        final var expected = new BattleSkillInitSnapshot(ActiveEnum.HIT_AND_RUN, 4, type);

        Assertions.assertEquals(expected, mapper.readValue(mapper.writeValueAsString(expected), BattleSkillInitSnapshot.class));
    }
}
