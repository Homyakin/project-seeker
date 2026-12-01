package ru.homyakin.seeker.game.item.storm;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import ru.homyakin.seeker.game.battle.skill.active_impl.ActiveEnum;
import ru.homyakin.seeker.game.item.models.AttackType;
import ru.homyakin.seeker.game.item.models.DefenseType;
import ru.homyakin.seeker.game.item.models.Item;
import ru.homyakin.seeker.game.item.models.ItemAttack;
import ru.homyakin.seeker.game.item.models.ItemDefense;
import ru.homyakin.seeker.game.item.models.ItemObject;
import ru.homyakin.seeker.game.item.models.ItemRarity;
import ru.homyakin.seeker.game.item.models.Modifier;
import ru.homyakin.seeker.game.personage.models.PersonageSlot;

class ItemProgressionTest {

    @Test
    void valueAtLevelCoversZeroAndGrowthRoundingBoundaries() {
        Assertions.assertAll(
            () -> Assertions.assertEquals(0, ItemProgression.valueAtLevel(0, 0)),
            () -> Assertions.assertEquals(0, ItemProgression.valueAtLevel(0, Integer.MAX_VALUE)),
            () -> Assertions.assertEquals(59, ItemProgression.valueAtLevel(59, 0)),
            () -> Assertions.assertEquals(117, ItemProgression.valueAtLevel(59, 59)),
            () -> Assertions.assertEquals(118, ItemProgression.valueAtLevel(59, 60)),
            () -> Assertions.assertEquals(60, ItemProgression.valueAtLevel(60, 0)),
            () -> Assertions.assertEquals(119, ItemProgression.valueAtLevel(60, 59)),
            () -> Assertions.assertEquals(120, ItemProgression.valueAtLevel(60, 60)),
            () -> Assertions.assertEquals(Optional.of(0), ItemEnhancementDelta.next(
                object(List.of(), Optional.empty(), 59), 30).health()),
            () -> Assertions.assertEquals(Optional.of(1), ItemEnhancementDelta.next(
                object(List.of(), Optional.empty(), 60), 30).health())
        );
    }

    @Test
    void valueAtLevelRoundsAccumulatedHalfUp() {
        Assertions.assertAll(
            () -> Assertions.assertEquals(3, ItemProgression.valueAtLevel(3, 9)),
            () -> Assertions.assertEquals(4, ItemProgression.valueAtLevel(3, 10)),
            () -> Assertions.assertEquals(4, ItemProgression.valueAtLevel(3, 11)),
            () -> Assertions.assertEquals(92, ItemProgression.valueAtLevel(90, 1))
        );
    }

    @Test
    void valueAtLevelIsCalculatedDirectlyFromBase() {
        Assertions.assertAll(
            () -> Assertions.assertEquals(61, ItemProgression.valueAtLevel(60, 1)),
            () -> Assertions.assertEquals(90, ItemProgression.valueAtLevel(60, 30)),
            () -> Assertions.assertEquals(120, ItemProgression.valueAtLevel(60, 60)),
            () -> Assertions.assertEquals(180, ItemProgression.valueAtLevel(60, 120)),
            () -> Assertions.assertEquals(
                ItemProgression.valueAtLevel(73, 17) + 73,
                ItemProgression.valueAtLevel(73, 77)
            )
        );
    }

    @Test
    void itemGrowsEveryAttackPartIndependentlyAndPreservesKeys() {
        final var object = object(
            List.of(
                new ItemAttack(AttackType.SLASH, 1, 1, 60),
                new ItemAttack(AttackType.MAGICAL, 2, 3, 90)
            ),
            Optional.of(new ItemDefense(DefenseType.ARCANE, 150)),
            90
        );

        final var enhanced = item(object, 1);

        Assertions.assertEquals(92, enhanced.health());
        Assertions.assertEquals(
            List.of(
                new ItemAttack(AttackType.SLASH, 1, 1, 61),
                new ItemAttack(AttackType.MAGICAL, 2, 3, 92)
            ),
            enhanced.itemAttacks()
        );
        Assertions.assertEquals(
            Optional.of(new ItemDefense(DefenseType.ARCANE, 153)),
            enhanced.itemDefense()
        );
    }

    @Test
    void enhancementDeltaIsTheDifferenceOfAdjacentItemsAndCanBeReversedExactly() {
        final var object = object(
            List.of(
                new ItemAttack(AttackType.PIERCE, 1, 2, 70),
                new ItemAttack(AttackType.BLUNT, 3, 3, 110)
            ),
            Optional.of(new ItemDefense(DefenseType.PLATE, 130)),
            170
        );
        final var current = item(object, 7);
        final var next = item(object, 8);
        final var delta = ItemEnhancementDelta.next(object, 7);

        Assertions.assertEquals(next.health(), current.health() + delta.health().orElseThrow());
        Assertions.assertEquals(current.health(), next.health() - delta.health().orElseThrow());
        for (int i = 0; i < current.itemAttacks().size(); i++) {
            Assertions.assertEquals(
                next.itemAttacks().get(i).attack(),
                current.itemAttacks().get(i).attack() + delta.attacks().get(i).attack()
            );
            Assertions.assertEquals(
                current.itemAttacks().get(i).attack(),
                next.itemAttacks().get(i).attack() - delta.attacks().get(i).attack()
            );
        }
        Assertions.assertEquals(
            next.itemDefense().orElseThrow().defense(),
            current.itemDefense().orElseThrow().defense() + delta.defense().orElseThrow().defense()
        );
        Assertions.assertEquals(
            current.itemDefense().orElseThrow().defense(),
            next.itemDefense().orElseThrow().defense() - delta.defense().orElseThrow().defense()
        );
    }

    @Test
    void enhancementIncreasesTelescopeToTheDirectItem() {
        final var base = 73;
        final var startLevel = 11;
        final var endLevel = 84;
        final var object = object(List.of(), Optional.empty(), base);
        var transitionSum = 0;
        for (int level = startLevel; level < endLevel; level++) {
            transitionSum += ItemEnhancementDelta.next(object, level).health().orElseThrow();
        }

        Assertions.assertEquals(
            item(object, endLevel).health(),
            item(object, startLevel).health() + transitionSum
        );
    }

    @Test
    void enhancingItemLeavesSecondaryCharacteristicsAndInstanceDataUnchanged() {
        final var modifier = new Modifier(ActiveEnum.BERSERK);
        final var object = new ItemObject(
            "mixed",
            Set.of(PersonageSlot.MAIN_HAND, PersonageSlot.OFF_HAND),
            List.of(new ItemAttack(AttackType.SLASH, 2, 4, 90)),
            Optional.of(new ItemDefense(DefenseType.LEATHER, 120)),
            180,
            17,
            13,
            0.75,
            321,
            42,
            9,
            Map.of()
        );
        final var base = new Item(object, Optional.of(modifier), ItemRarity.LEGENDARY, 0);
        final var enhanced = new Item(object, Optional.of(modifier), ItemRarity.LEGENDARY, 17);

        Assertions.assertAll(
            () -> Assertions.assertEquals(base.critChance(), enhanced.critChance()),
            () -> Assertions.assertEquals(base.dodgeChance(), enhanced.dodgeChance()),
            () -> Assertions.assertEquals(base.critMultiplier(), enhanced.critMultiplier()),
            () -> Assertions.assertEquals(base.speed(), enhanced.speed()),
            () -> Assertions.assertEquals(base.baseThreat(), enhanced.baseThreat()),
            () -> Assertions.assertEquals(base.impact(), enhanced.impact()),
            () -> Assertions.assertEquals(base.rarity(), enhanced.rarity()),
            () -> Assertions.assertEquals(base.modifier(), enhanced.modifier()),
            () -> Assertions.assertEquals(base.object().slots(), enhanced.object().slots()),
            () -> Assertions.assertEquals(base.itemAttacks().getFirst().attackType(),
                enhanced.itemAttacks().getFirst().attackType()),
            () -> Assertions.assertEquals(base.itemAttacks().getFirst().minRange(),
                enhanced.itemAttacks().getFirst().minRange()),
            () -> Assertions.assertEquals(base.itemAttacks().getFirst().maxRange(),
                enhanced.itemAttacks().getFirst().maxRange())
        );
    }

    @Test
    void invalidValuesAndUnrepresentableResultsFailExplicitly() {
        Assertions.assertAll(
            () -> Assertions.assertThrows(IllegalArgumentException.class,
                () -> ItemProgression.valueAtLevel(-1, 0)),
            () -> Assertions.assertThrows(IllegalArgumentException.class,
                () -> ItemProgression.valueAtLevel(1, -1)),
            () -> Assertions.assertThrows(ArithmeticException.class,
                () -> ItemProgression.valueAtLevel(Integer.MAX_VALUE, 1))
        );
    }

    private static Item item(ItemObject object, int level) {
        return new Item(object, Optional.empty(), ItemRarity.COMMON, level);
    }

    private static ItemObject object(
        List<ItemAttack> attacks,
        Optional<ItemDefense> defense,
        int health
    ) {
        return new ItemObject(
            "test",
            Set.of(PersonageSlot.MAIN_HAND),
            attacks,
            defense,
            health,
            0,
            0,
            0,
            0,
            0,
            0,
            Map.of()
        );
    }
}
