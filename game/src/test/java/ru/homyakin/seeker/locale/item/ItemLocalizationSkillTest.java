package ru.homyakin.seeker.locale.item;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import ru.homyakin.seeker.game.battle.Position;
import ru.homyakin.seeker.game.battle.skill.active_impl.ActiveEnum;
import ru.homyakin.seeker.game.battle.targeting.TargetingTactic;
import ru.homyakin.seeker.game.item.loadout.entity.EquipmentLoadout;
import ru.homyakin.seeker.game.item.models.AttackType;
import ru.homyakin.seeker.game.item.models.Item;
import ru.homyakin.seeker.game.item.models.ItemAttack;
import ru.homyakin.seeker.game.item.models.ItemObject;
import ru.homyakin.seeker.game.item.models.ItemObjectLocale;
import ru.homyakin.seeker.game.item.models.ItemRarity;
import ru.homyakin.seeker.game.item.models.Inventory;
import ru.homyakin.seeker.game.item.models.PersonageItem;
import ru.homyakin.seeker.game.item.models.PutOnItemResult;
import ru.homyakin.seeker.game.item.models.Modifier;
import ru.homyakin.seeker.game.item.models.ModifierType;
import ru.homyakin.seeker.game.item.modifier.models.ModifierLocale;
import ru.homyakin.seeker.game.personage.models.PersonageSlot;
import ru.homyakin.seeker.game.personage.models.PersonageId;
import ru.homyakin.seeker.locale.Language;
import ru.homyakin.seeker.locale.LocalizationInitializer;
import ru.homyakin.seeker.locale.WordForm;

class ItemLocalizationSkillTest {
    @BeforeAll
    static void initLocalization() {
        LocalizationInitializer.initLocale();
    }

    @Test
    void fullItemOmitsSkillDescription() {
        final var text = ItemLocalization.fullItem(Language.RU, itemWithThreeSkillPoints());
        Assertions.assertAll(
            () -> Assertions.assertTrue(text.contains("Проверочный клинок")),
            () -> Assertions.assertFalse(text.contains("Двойная атака")),
            () -> Assertions.assertFalse(text.contains("15% сохранённой атаки")),
            () -> Assertions.assertFalse(text.contains("15 дополнительного урона")),
            () -> Assertions.assertFalse(text.contains("${"))
        );
    }

    @Test
    void inventoryLoadoutAndEquipmentActionsOmitSkillDescriptions() {
        final var equipped = personageItem(true);
        final var bagItem = personageItem(false);
        final var inventory = new Inventory(List.of(equipped));
        final var loadout = new EquipmentLoadout(
            1L, PersonageId.from(1L), "Проверка", List.of(equipped.id()), Position.FRONT,
            TargetingTactic.THREAT, Set.of()
        );
        final var texts = List.of(
            ItemLocalization.equipment(Language.RU, inventory),
            ItemLocalization.bag(Language.RU, new Inventory(List.of(bagItem)), 0),
            ItemLocalization.loadoutDetail(Language.RU, loadout, inventory, false),
            ItemLocalization.initCreateLoadout(Language.RU, inventory, false),
            ItemLocalization.successPutOn(Language.RU, new PutOnItemResult(equipped, List.of(bagItem))),
            ItemLocalization.successTakeOff(Language.RU, equipped),
            ItemLocalization.fullItem(Language.RU, equipped, "/test"),
            ItemLocalization.fullItemForShopSlot(Language.RU, equipped, PersonageSlot.MAIN_HAND, "/test")
        );

        for (final var text : texts) {
            Assertions.assertTrue(text.contains("Проверочный клинок"), text);
            Assertions.assertFalse(text.contains("Двойная атака"), text);
            Assertions.assertFalse(text.contains("15% сохранённой атаки"), text);
            Assertions.assertFalse(text.contains("15 дополнительного урона"), text);
            Assertions.assertFalse(text.contains("${"), text);
        }
    }

    private static PersonageItem personageItem(boolean equipped) {
        final var item = itemWithThreeSkillPoints();
        return new PersonageItem(
            1L, 1, item.object(), Optional.of(1), item.modifier(), item.rarity(),
            Optional.of(PersonageId.from(1L)), equipped, 0
        );
    }

    private static Item itemWithThreeSkillPoints() {
        final var object = new ItemObject(
            "test_blade",
            Set.of(PersonageSlot.MAIN_HAND),
            List.of(new ItemAttack(AttackType.SLASH, 1, 1, 120)),
            Optional.empty(),
            0,
            0,
            0,
            0,
            0,
            0,
            0,
            Map.of(Language.RU, new ItemObjectLocale("Проверочный клинок", WordForm.MASCULINE))
        );
        final var modifier = new Modifier(
            "double",
            ActiveEnum.DOUBLE_ATTACK,
            ModifierType.ATTACK,
            Set.of(PersonageSlot.MAIN_HAND),
            Map.of(Language.RU, new ModifierLocale(Map.of(WordForm.MASCULINE, "Двойной")))
        );
        return new Item(object, Optional.of(modifier), ItemRarity.EPIC);
    }
}
