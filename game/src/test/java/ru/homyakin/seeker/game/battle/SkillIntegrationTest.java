package ru.homyakin.seeker.game.battle;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import ru.homyakin.seeker.game.battle.skill.SkillRank;
import ru.homyakin.seeker.game.battle.skill.SkillType;
import ru.homyakin.seeker.game.battle.skill.active_impl.ActiveEnum;
import ru.homyakin.seeker.game.event.world_raid.entity.WorldRaidPersonage;
import ru.homyakin.seeker.game.item.models.AttackType;
import ru.homyakin.seeker.game.item.models.Item;
import ru.homyakin.seeker.game.item.models.ItemAttack;
import ru.homyakin.seeker.game.item.models.ItemObject;
import ru.homyakin.seeker.game.item.models.ItemRarity;
import ru.homyakin.seeker.utils.RandomUtils;

class SkillIntegrationTest {
    @Test
    void itemParticipantsUseProportionalSkillsAndWorldTemplatesKeepFixedSkills() {
        final var player = new BattlePersonage(List.of(item()), Position.FRONT, Map.of(ActiveEnum.THORNS, 4));
        final var npc = new BattlePersonage(new WorldRaidPersonage(
            List.of(new WorldRaidPersonage.PersonageSkill(ActiveEnum.THORNS, SkillRank.FIRST)),
            10_000, 0, 0, 0.0, 100, 10,
            List.of(new WorldRaidPersonage.AttackTemplate(AttackType.SLASH, 1, 100)),
            List.of(), Position.FRONT
        ), Position.FRONT);

        Assertions.assertAll(
            () -> Assertions.assertTrue(player.scalingSkills().has(ActiveEnum.THORNS)),
            () -> Assertions.assertFalse(player.hasFixedSkill(ActiveEnum.THORNS)),
            () -> Assertions.assertEquals(SkillType.PROPORTIONAL, player.skillSnapshots().getFirst().type()),
            () -> Assertions.assertFalse(npc.scalingSkills().has(ActiveEnum.THORNS)),
            () -> Assertions.assertTrue(npc.hasFixedSkill(ActiveEnum.THORNS)),
            () -> Assertions.assertEquals(SkillType.FIXED, npc.skillSnapshots().getFirst().type())
        );
    }

    @Test
    void mixedBattleKeepsNpcReactionsAndThePlayersCompleteAttackVector() {
        final var player = new BattlePersonage(
            List.of(item()), Position.FRONT, Map.of(ActiveEnum.DOUBLE_ATTACK, 8)
        );
        final var npc = BattlePersonage.forFixedSkills(
            List.of(item()), Position.FRONT, Map.of(ActiveEnum.THORNS, 4), Optional.empty()
        );
        final BattleRandom successful = (sequence, minimum, maximum) ->
            sequence.startsWith("skill-damage-") ? 0 : minimum;
        final var context = new BattleContext(List.of(player), List.of(npc), successful);
        final var log = new BattleActionLog();

        RandomUtils.withSeed(23, () -> player.move(context, log, 1));

        final var proportional = log.events().stream().filter(BattleEvent.ScalingSkillDamage.class::isInstance)
            .map(BattleEvent.ScalingSkillDamage.class::cast).toList();
        Assertions.assertEquals(1, proportional.size());
        Assertions.assertEquals(ActiveEnum.DOUBLE_ATTACK, proportional.getFirst().skill());
        Assertions.assertEquals(Map.of(AttackType.SLASH, 100, AttackType.PIERCE, 50), proportional.getFirst().basis());
        Assertions.assertEquals(30, proportional.getFirst().coefficientNumerator());
        Assertions.assertEquals(100, proportional.getFirst().coefficientDenominator());
        Assertions.assertTrue(log.events().stream().filter(BattleEvent.SkillDamage.class::isInstance)
            .map(BattleEvent.SkillDamage.class::cast).anyMatch(event -> event.skill() == ActiveEnum.THORNS));
        Assertions.assertTrue(player.actualDamageTaken() > 0);
        Assertions.assertEquals(npc.actualDamageTaken(), player.battlePersonageStats().damageDealt());
    }

    @Test
    void completeBattleSnapshotKeepsTheAbilityTypes() {
        final var player = new BattlePersonage(
            List.of(item()), Position.FRONT, Map.of(ActiveEnum.DOUBLE_ATTACK, 4)
        );
        final var npc = BattlePersonage.forFixedSkills(
            List.of(item()), Position.FRONT, Map.of(ActiveEnum.THORNS, 4), Optional.empty()
        );

        final var result = new Battle(23).process(List.of(player), List.of(npc), 10_000);

        Assertions.assertEquals(SkillType.PROPORTIONAL,
            result.initState().personagesById().get(player.id()).skills().getFirst().type());
        Assertions.assertEquals(SkillType.FIXED,
            result.initState().personagesById().get(npc.id()).skills().getFirst().type());
    }

    @Test
    void primaryAttackTypeUsesStableEnumOrderWhenTotalsAreEqual() {
        final var object = new ItemObject(null, Set.of(), List.of(
            new ItemAttack(AttackType.MAGICAL, 1, 1, 100),
            new ItemAttack(AttackType.SLASH, 1, 1, 100)
        ), Optional.empty(), 1_000, 0, 0, 0, 100, 10, 0, Map.of());
        final var personage = new BattlePersonage(List.of(Item.fromObject(object)), Position.FRONT);

        Assertions.assertEquals(Optional.of(AttackType.SLASH), personage.primaryAttackType());
    }

    private static Item item() {
        return new Item(new ItemObject(null, Set.of(), List.of(
            new ItemAttack(AttackType.SLASH, 1, 1, 100),
            new ItemAttack(AttackType.PIERCE, 1, 1, 50)
        ), Optional.empty(), 10_000, 0, 0, 0, 100, 10, 0, Map.of()), Optional.empty(), ItemRarity.COMMON);
    }
}
