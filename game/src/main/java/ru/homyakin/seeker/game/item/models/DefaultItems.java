package ru.homyakin.seeker.game.item.models;

import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import ru.homyakin.seeker.game.item.catalog.EquipmentCatalogLoader;
import ru.homyakin.seeker.game.personage.models.Characteristics;
import ru.homyakin.seeker.game.personage.models.PersonageSlot;

/** Built-in items from the game's only equipment catalog. */
public final class DefaultItems {
    private static final Map<PersonageSlot, Item> ITEMS = EquipmentCatalogLoader.loadValidated().defaultItems().stream()
        .collect(Collectors.toUnmodifiableMap(
            object -> object.slots().iterator().next(),
            object -> new Item(object, Optional.empty(), ItemRarity.COMMON, 0)
        ));
    public static final Item MAIN_FIST = ITEMS.get(PersonageSlot.MAIN_HAND);
    public static final Item OFF_FIST = ITEMS.get(PersonageSlot.OFF_HAND);
    public static final Item PANTS = ITEMS.get(PersonageSlot.PANTS);
    public static final Item SHIRT = ITEMS.get(PersonageSlot.BODY);
    public static final Item SHOES = ITEMS.get(PersonageSlot.SHOES);
    public static final Item HELMET = ITEMS.get(PersonageSlot.HELMET);
    public static final Item GLOVES = ITEMS.get(PersonageSlot.GLOVES);

    private DefaultItems() {
    }

    public static Map<PersonageSlot, Item> itemsBySlot() {
        return ITEMS;
    }

    public static Optional<Item> defaultItemForSlot(PersonageSlot slot, Set<PersonageSlot> occupiedSlots) {
        return occupiedSlots.contains(slot) ? Optional.empty() : Optional.of(ITEMS.get(slot));
    }

    public static Characteristics characteristicsForFreeSlots(Set<PersonageSlot> occupiedSlots) {
        return ITEMS.entrySet().stream().filter(entry -> !occupiedSlots.contains(entry.getKey()))
            .map(entry -> entry.getValue().visibleCharacteristics())
            .collect(Characteristics::empty, Characteristics::add, Characteristics::add);
    }
}
