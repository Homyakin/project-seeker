package ru.homyakin.seeker.locale.item;

import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import ru.homyakin.seeker.game.battle.Position;
import ru.homyakin.seeker.game.battle.targeting.TargetingTactic;
import ru.homyakin.seeker.game.item.DefaultItemProvider;
import ru.homyakin.seeker.game.item.loadout.entity.EquipmentLoadout;
import ru.homyakin.seeker.game.item.models.Inventory;
import ru.homyakin.seeker.game.item.models.Item;
import ru.homyakin.seeker.game.item.models.ItemObject;
import ru.homyakin.seeker.game.item.models.ItemObjectLocale;
import ru.homyakin.seeker.game.personage.models.PersonageId;
import ru.homyakin.seeker.game.personage.models.PersonageSlot;
import ru.homyakin.seeker.locale.Language;
import ru.homyakin.seeker.locale.LocalizationInitializer;

class ItemLocalizationDefaultItemsTest {
    private static final Inventory EMPTY_INVENTORY = new Inventory(List.of());
    private static final EquipmentLoadout EMPTY_LOADOUT = new EquipmentLoadout(
        1L, PersonageId.from(1L), "Пустой комплект", List.of(), Position.FRONT, TargetingTactic.THREAT, java.util.Set.of()
    );

    @BeforeAll
    static void initLocalization() {
        LocalizationInitializer.initLocale();
    }

    @Test
    void allFullAndCompactViewsUseTheExplicitSnapshotWithoutFallingBackToStaticDefaults() {
        final var defaults = new EnumMap<>(new DefaultItemProvider().defaultsBySlot());
        final var original = defaults.get(PersonageSlot.MAIN_HAND);
        final var object = original.object();
        defaults.put(PersonageSlot.MAIN_HAND, new Item(
            new ItemObject(
                object.code(), object.slots(), object.attacks(), object.defense(), object.health(), object.critChance(),
                object.dodgeChance(), object.critMultiplier(), object.speed(), object.baseThreat(), object.impact(),
                Map.of(Language.RU, new ItemObjectLocale(
                    "Контрольный кулак", object.locales().get(Language.RU).form()
                ))
            ),
            original.modifier(), original.rarity(), original.enhanceLevel()
        ));
        final var snapshot = Map.copyOf(defaults);
        final var views = List.of(
            ItemLocalization.equipment(Language.RU, EMPTY_INVENTORY, snapshot),
            ItemLocalization.compactInventory(Language.RU, EMPTY_INVENTORY, 0, snapshot),
            ItemLocalization.loadoutDetail(Language.RU, EMPTY_LOADOUT, EMPTY_INVENTORY, false, snapshot),
            ItemLocalization.loadoutDetail(Language.RU, EMPTY_LOADOUT, EMPTY_INVENTORY, true, snapshot),
            ItemLocalization.initCreateLoadout(Language.RU, EMPTY_INVENTORY, false, snapshot),
            ItemLocalization.initCreateLoadout(Language.RU, EMPTY_INVENTORY, true, snapshot)
        );

        for (final var view : views) {
            Assertions.assertTrue(view.contains("Контрольный кулак"), view);
            Assertions.assertFalse(view.contains("${"), view);
        }
    }

    @Test
    void currentDefaultItemsMatchTheirFullItemCards() {
        final var snapshot = new DefaultItemProvider().defaultsBySlot();
        final var view = ItemLocalization.equipment(Language.RU, EMPTY_INVENTORY, snapshot);
        for (final var item : snapshot.values()) {
            Assertions.assertTrue(view.contains(ItemLocalization.fullItem(Language.RU, item).trim()));
        }
        Assertions.assertEquals(120, snapshot.get(PersonageSlot.MAIN_HAND).itemAttacks().getFirst().attack());
        Assertions.assertEquals(view, ItemLocalization.equipment(Language.RU, EMPTY_INVENTORY));
    }
}
