package ru.homyakin.seeker.game.item.catalog;

/** Resource locations of the only supported equipment catalog. */
public record EquipmentCatalogRelease(String itemObjectsPath, String itemModifiersPath, String defaultItemsPath) {
    private static final String FOLDER = "game-data/catalog/";
    private static final EquipmentCatalogRelease CURRENT = new EquipmentCatalogRelease(
        FOLDER + "item_objects.toml", FOLDER + "item_modifiers.toml", FOLDER + "default_items.toml"
    );

    public static EquipmentCatalogRelease current() {
        return CURRENT;
    }
}
