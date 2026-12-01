package ru.homyakin.seeker.game.item.catalog;

import java.io.IOException;
import java.io.InputStream;
import java.util.function.Function;

/**
 * Loads the game's equipment catalog without invoking application startup or database code.
 */
public final class EquipmentCatalogLoader {
    private static final String FOLDER = "game-data/catalog/";

    private EquipmentCatalogLoader() {
    }

    public static LoadedEquipmentCatalog load() {
        final var itemObjects = loadResource(
            FOLDER + "item_objects.toml",
            stream -> ItemObjectsToml.load(stream).itemObjects()
        );
        final var modifiers = loadResource(
            FOLDER + "item_modifiers.toml",
            stream -> ItemModifiersToml.load(stream).modifiers()
        );
        final var defaultItems = loadResource(
            FOLDER + "default_items.toml",
            stream -> ItemObjectsToml.load(stream).itemObjects()
        );
        return new LoadedEquipmentCatalog(itemObjects, modifiers, defaultItems);
    }

    private static <T> T loadResource(String path, Function<InputStream, T> loader) {
        final var classLoader = EquipmentCatalogLoader.class.getClassLoader();
        final var resource = classLoader.getResourceAsStream(path);
        if (resource == null) {
            throw new IllegalStateException("Equipment catalog resource is missing: " + path);
        }
        try (resource) {
            return loader.apply(resource);
        } catch (IOException e) {
            throw new IllegalStateException("Failed to close equipment catalog resource: " + path, e);
        } catch (RuntimeException e) {
            throw new IllegalStateException("Failed to load equipment catalog resource: " + path, e);
        }
    }
}
