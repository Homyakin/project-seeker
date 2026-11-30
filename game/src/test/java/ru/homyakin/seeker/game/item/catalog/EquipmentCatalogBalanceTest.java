package ru.homyakin.seeker.game.item.catalog;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import ru.homyakin.seeker.game.item.models.AttackType;
import ru.homyakin.seeker.game.item.models.ItemAttack;
import ru.homyakin.seeker.game.item.models.ItemObject;
import ru.homyakin.seeker.game.item.storm.ItemProgression;

class EquipmentCatalogBalanceTest {
    private static final LoadedEquipmentCatalog CATALOG = EquipmentCatalogLoader.loadValidated();

    @Test
    void ceremonialClothRetainsItsReviewedSpeed() {
        final var objects = objectsByCode(CATALOG);
        Assertions.assertEquals(40, objects.get("ceremonial_tunic").speed());
        Assertions.assertEquals(30, objects.get("ceremonial_trousers").speed());
    }

    @Test
    void halberdTradesThirdLineReachForOneGrowingBaseStepOfDamage() {
        final var objects = objectsByCode(CATALOG);
        final var halberd = objects.get("halberd");
        final var crossbow = objects.get("crossbow");
        final var halberdAttack = halberd.attacks().getFirst();
        final var crossbowAttack = crossbow.attacks().getFirst();

        Assertions.assertEquals(List.of(new ItemAttack(AttackType.PIERCE, 1, 3, 360)), crossbow.attacks());
        Assertions.assertEquals(crossbow.slots(), halberd.slots());
        Assertions.assertEquals(crossbowAttack.attackType(), halberdAttack.attackType());
        Assertions.assertTrue(halberdAttack.isAvailableAt(1));
        Assertions.assertTrue(halberdAttack.isAvailableAt(2));
        Assertions.assertFalse(halberdAttack.isAvailableAt(3));
        Assertions.assertTrue(crossbowAttack.isAvailableAt(3));
        Assertions.assertEquals(60, halberdAttack.attack() - crossbowAttack.attack());
        Assertions.assertEquals(480, objects.get("two_handed_sword").attacks().getFirst().attack());
        Assertions.assertEquals(480, objects.get("command_staff").attacks().getFirst().attack());
    }

    @Test
    void halberdKeepsExactPositiveGrowthAndItsDamageTradeoffThroughLevel75() {
        final var objects = objectsByCode(CATALOG);
        final var halberd = objects.get("halberd");
        final var crossbow = objects.get("crossbow");
        final var sword = objects.get("two_handed_sword");
        final var commandStaff = objects.get("command_staff");
        Assertions.assertTrue(ItemProgression.maxSupportedLevel(halberd) >= 75);

        for (int level = 0; level <= 75; level++) {
            final var state = ItemProgression.state(halberd, level);
            final var attack = state.attacks().getFirst();
            final var crossbowAttack = ItemProgression.state(crossbow, level).attacks().getFirst();
            final var swordAttack = ItemProgression.state(sword, level).attacks().getFirst();
            final var commandAttack = ItemProgression.state(commandStaff, level).attacks().getFirst();
            final var label = "halberd +" + level;
            Assertions.assertEquals(List.of(new ItemAttack(AttackType.PIERCE, 1, 2, 420 + 7 * level)),
                state.attacks(), label);
            Assertions.assertTrue(attack.attack() > crossbowAttack.attack(), label);
            Assertions.assertTrue(attack.attack() < swordAttack.attack(), label);
            Assertions.assertTrue(attack.attack() < commandAttack.attack(), label);
            Assertions.assertEquals(0, state.health(), label);
            Assertions.assertTrue(state.defense().isEmpty(), label);
            if (level < 75) {
                Assertions.assertEquals(
                    new ItemProgression.Delta(0,
                        List.of(new ItemProgression.AttackDelta(AttackType.PIERCE, 1, 2, 7)),
                        Optional.empty()),
                    ItemProgression.transition(halberd, level), label
                );
            }
        }
        Assertions.assertEquals(945, ItemProgression.state(halberd, 75).attacks().getFirst().attack());
    }

    private static Map<String, ItemObject> objectsByCode(LoadedEquipmentCatalog catalog) {
        return catalog.itemObjects().stream().collect(Collectors.toUnmodifiableMap(
            ItemObject::code,
            Function.identity()
        ));
    }

}
