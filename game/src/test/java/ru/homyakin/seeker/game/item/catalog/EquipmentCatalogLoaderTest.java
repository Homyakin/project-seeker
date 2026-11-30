package ru.homyakin.seeker.game.item.catalog;

import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

class EquipmentCatalogLoaderTest {
    @Test
    void loadsTheCompleteEquipmentCatalog() {
        final var catalog = EquipmentCatalogLoader.loadValidated();
        Assertions.assertEquals(63, catalog.itemObjects().size());
        Assertions.assertEquals(15, catalog.modifiers().size());
        Assertions.assertEquals(7, catalog.defaultItems().size());
    }

    @Test
    void reportsMissingResourcesBeforeLoadingAnyCatalog() {
        final var release = new EquipmentCatalogRelease(
            "missing/item_objects.toml", "missing/item_modifiers.toml", "missing/default_items.toml"
        );
        final var exception = Assertions.assertThrows(
            IllegalStateException.class, () -> EquipmentCatalogLoader.load(release)
        );
        Assertions.assertTrue(exception.getMessage().contains("missing/item_objects.toml"));
    }
}
