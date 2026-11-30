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
    void rejectsAnIncompleteEquipmentCatalog() {
        final var catalog = EquipmentCatalogLoader.load();
        final var incomplete = new LoadedEquipmentCatalog(
            catalog.release(), catalog.itemObjects().subList(1, catalog.itemObjects().size()),
            catalog.modifiers(), catalog.defaultItems()
        );
        Assertions.assertThrows(IllegalStateException.class, () -> EquipmentCatalogValidator.validate(incomplete));
    }

    @Test
    void rejectsDuplicatedEquipmentCodes() {
        final var catalog = EquipmentCatalogLoader.load();
        final var duplicated = new ArrayList<>(catalog.itemObjects());
        duplicated.set(0, duplicated.get(1));
        final var invalid = new LoadedEquipmentCatalog(
            catalog.release(), duplicated, catalog.modifiers(), catalog.defaultItems()
        );
        Assertions.assertThrows(IllegalStateException.class, () -> EquipmentCatalogValidator.validate(invalid));
    }
}
