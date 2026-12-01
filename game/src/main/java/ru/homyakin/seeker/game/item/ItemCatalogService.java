package ru.homyakin.seeker.game.item;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import ru.homyakin.seeker.game.item.catalog.EquipmentCatalogLoader;
import ru.homyakin.seeker.game.item.catalog.LoadedEquipmentCatalog;
import ru.homyakin.seeker.game.item.database.ItemModifierDao;
import ru.homyakin.seeker.game.item.database.ItemObjectDao;

@Service
public class ItemCatalogService {
    private final ItemObjectDao itemObjectDao;
    private final ItemModifierDao itemModifierDao;

    public ItemCatalogService(
        ItemObjectDao itemObjectDao,
        ItemModifierDao itemModifierDao
    ) {
        this.itemObjectDao = itemObjectDao;
        this.itemModifierDao = itemModifierDao;
    }

    @Transactional
    public LoadedEquipmentCatalog load() {
        final var catalog = EquipmentCatalogLoader.load();
        catalog.itemObjects().forEach(itemObjectDao::save);
        catalog.modifiers().forEach(itemModifierDao::save);
        return catalog;
    }
}
