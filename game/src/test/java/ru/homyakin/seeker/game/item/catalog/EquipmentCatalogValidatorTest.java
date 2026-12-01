package ru.homyakin.seeker.game.item.catalog;

import java.util.ArrayList;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

class EquipmentCatalogValidatorTest {
    @Test
    void acceptsTheReviewedEquipment() {
        Assertions.assertDoesNotThrow(() -> EquipmentCatalogValidator.validate(EquipmentCatalogLoader.load()));
    }

    @Test
    void acceptsEquipmentAfterRemovingAnObject() {
        final var catalog = EquipmentCatalogLoader.load();
        final var reduced = new LoadedEquipmentCatalog(
            catalog.itemObjects().subList(1, catalog.itemObjects().size()),
            catalog.modifiers(), catalog.defaultItems()
        );
        Assertions.assertDoesNotThrow(() -> EquipmentCatalogValidator.validate(reduced));
    }

    @Test
    void rejectsDuplicatedEquipmentCodes() {
        final var catalog = EquipmentCatalogLoader.load();
        final var duplicated = new ArrayList<>(catalog.itemObjects());
        duplicated.add(duplicated.getFirst());
        final var invalid = new LoadedEquipmentCatalog(
            duplicated, catalog.modifiers(), catalog.defaultItems()
        );
        Assertions.assertThrows(IllegalStateException.class, () -> EquipmentCatalogValidator.validate(invalid));
    }
}
