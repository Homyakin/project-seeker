package ru.homyakin.seeker.game.item.catalog;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import ru.homyakin.seeker.game.item.models.AttackType;
import ru.homyakin.seeker.game.item.models.Item;
import ru.homyakin.seeker.game.item.models.ItemAttack;
import ru.homyakin.seeker.game.item.models.ItemObject;
import ru.homyakin.seeker.game.item.models.ItemRarity;
import ru.homyakin.seeker.game.item.storm.ItemEnhancementDelta;

class EquipmentCatalogBalanceTest {
    private static final LoadedEquipmentCatalog CATALOG = EquipmentCatalogLoader.load();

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

        for (int level = 0; level <= 75; level++) {
            final var item = item(halberd, level);
            final var attack = item.itemAttacks().getFirst();
            final var crossbowAttack = item(crossbow, level).itemAttacks().getFirst();
            final var swordAttack = item(sword, level).itemAttacks().getFirst();
            final var commandAttack = item(commandStaff, level).itemAttacks().getFirst();
            final var label = "halberd +" + level;
            Assertions.assertEquals(List.of(new ItemAttack(AttackType.PIERCE, 1, 2, 420 + 7 * level)),
                item.itemAttacks(), label);
            Assertions.assertTrue(attack.attack() > crossbowAttack.attack(), label);
            Assertions.assertTrue(attack.attack() < swordAttack.attack(), label);
            Assertions.assertTrue(attack.attack() < commandAttack.attack(), label);
            Assertions.assertEquals(0, item.health(), label);
            Assertions.assertTrue(item.itemDefense().isEmpty(), label);
            if (level < 75) {
                Assertions.assertEquals(
                    new ItemEnhancementDelta(Optional.empty(),
                        List.of(new ItemEnhancementDelta.AttackDelta(AttackType.PIERCE, 1, 2, 7)),
                        Optional.empty()),
                    ItemEnhancementDelta.next(halberd, level), label
                );
            }
        }
        Assertions.assertEquals(945, item(halberd, 75).itemAttacks().getFirst().attack());
    }

    private static Item item(ItemObject object, int level) {
        return new Item(object, Optional.empty(), ItemRarity.COMMON, level);
    }

    private static Map<String, ItemObject> objectsByCode(LoadedEquipmentCatalog catalog) {
        return catalog.itemObjects().stream().collect(Collectors.toUnmodifiableMap(
            ItemObject::code,
            Function.identity()
        ));
    }

}
