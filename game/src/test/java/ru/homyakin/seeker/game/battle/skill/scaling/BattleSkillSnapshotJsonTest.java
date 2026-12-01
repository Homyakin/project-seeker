package ru.homyakin.seeker.game.battle.skill.scaling;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import ru.homyakin.seeker.game.battle.BattleSkillInitSnapshot;
import ru.homyakin.seeker.game.battle.skill.SkillType;
import ru.homyakin.seeker.game.battle.skill.active_impl.ActiveEnum;

class BattleSkillSnapshotJsonTest {
    @ParameterizedTest
    @EnumSource(SkillType.class)
    void abilityTypeRoundTrips(SkillType type) throws Exception {
        final var mapper = new ObjectMapper();
        final var expected = new BattleSkillInitSnapshot(ActiveEnum.HIT_AND_RUN, 4, type);

        Assertions.assertEquals(expected, mapper.readValue(mapper.writeValueAsString(expected), BattleSkillInitSnapshot.class));
    }
}
