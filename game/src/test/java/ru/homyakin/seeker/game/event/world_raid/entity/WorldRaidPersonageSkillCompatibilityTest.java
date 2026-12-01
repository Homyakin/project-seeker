package ru.homyakin.seeker.game.event.world_raid.entity;

import com.fasterxml.jackson.dataformat.toml.TomlMapper;
import java.util.List;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import ru.homyakin.seeker.game.battle.BattlePersonage;
import ru.homyakin.seeker.game.battle.Position;
import ru.homyakin.seeker.game.battle.skill.SkillRank;
import ru.homyakin.seeker.game.battle.skill.SkillType;
import ru.homyakin.seeker.game.battle.skill.active_impl.ActiveEnum;
import ru.homyakin.seeker.game.item.models.AttackType;
import ru.homyakin.seeker.game.item.models.DefenseType;
import ru.homyakin.seeker.utils.JsonUtils;

class WorldRaidPersonageSkillCompatibilityTest {
    @Test
    void oldJsonAndConstructorKeepTheSameFixedNpcSkill() {
        final var json = new JsonUtils();
        final var expected = new WorldRaidPersonage.PersonageSkill(ActiveEnum.SELF_HEAL, SkillRank.FIFTH);
        final var plain = json.fromString(
            "{\"activeEnum\":\"SELF_HEAL\",\"rank\":\"FIFTH\"}", WorldRaidPersonage.PersonageSkill.class);
        final var labeled = json.fromString(
            "{\"activeEnum\":\"SELF_HEAL\",\"rank\":\"FIFTH\",\"version\":\"LEGACY_SKILLS_V1\"}",
            WorldRaidPersonage.PersonageSkill.class);

        Assertions.assertEquals(expected, plain);
        Assertions.assertEquals(expected, labeled);
    }

    @Test
    void historicalTomlLabelsAreIgnoredWithoutSelectingCombatRules() throws Exception {
        final var document = TomlMapper.builder().build().readValue(
            """
                [[skills]]
                activeEnum = "THORNS"
                rank = "THIRD"

                [[skills]]
                activeEnum = "TEMPO_BREAK"
                rank = "FOURTH"
                version = "SCALING_SKILLS_V1"
                """, SkillsDocument.class);

        Assertions.assertEquals(List.of(
            new WorldRaidPersonage.PersonageSkill(ActiveEnum.THORNS, SkillRank.THIRD),
            new WorldRaidPersonage.PersonageSkill(ActiveEnum.TEMPO_BREAK, SkillRank.FOURTH)
        ), document.skills());
    }

    @Test
    void currentSkillRoundTripDoesNotWriteOldLabels() throws Exception {
        final var json = new JsonUtils();
        final var expected = new WorldRaidPersonage.PersonageSkill(ActiveEnum.ACCUMULATION, SkillRank.SECOND);
        final var encoded = json.mapToPostgresJson(expected).getValue();

        Assertions.assertEquals(expected, json.fromString(encoded, WorldRaidPersonage.PersonageSkill.class));
        Assertions.assertFalse(encoded.contains("version"));
    }

    @Test
    void fullWorldRaidRoundTripMaterializesTheFixedNpcSkillAndItsRank() throws Exception {
        final var expected = new WorldRaidPersonage(
            List.of(new WorldRaidPersonage.PersonageSkill(ActiveEnum.PRECISE_STRIKE, SkillRank.FOURTH)),
            1_200, 17, 9, 1.75, 340, 23,
            List.of(new WorldRaidPersonage.AttackTemplate(AttackType.PIERCE, 3, 140)),
            List.of(new WorldRaidPersonage.DefenseTemplate(DefenseType.LEATHER, 75)), Position.BACK);
        final var template = new WorldRaidTemplateBattleInfo(List.of(
            new WorldRaidTemplateBattleInfo.PersonageTemplate(2, expected)));
        final var json = new JsonUtils();
        final var encoded = json.mapToPostgresJson(template).getValue();
        final var restoredTemplate = json.fromString(encoded, WorldRaidTemplateBattleInfo.class);
        final var launched = new WorldRaidBattleGenerator().launchedFromTemplate(restoredTemplate);
        final var restored = launched.personagesOrEmpty().getFirst();
        final var personage = new BattlePersonage(restored, restored.position());
        final var skill = personage.skillSnapshots().getFirst();

        Assertions.assertAll(
            () -> Assertions.assertEquals(template, restoredTemplate),
            () -> Assertions.assertEquals(List.of(expected, expected), launched.personagesOrEmpty()),
            () -> Assertions.assertEquals(expected, restored),
            () -> Assertions.assertFalse(encoded.contains("version")),
            () -> Assertions.assertEquals(ActiveEnum.PRECISE_STRIKE, skill.code()),
            () -> Assertions.assertEquals(SkillRank.FOURTH.requiredPoints(), skill.points()),
            () -> Assertions.assertEquals(SkillType.FIXED, skill.type())
        );
    }

    private record SkillsDocument(List<WorldRaidPersonage.PersonageSkill> skills) { }
}
