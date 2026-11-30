package ru.homyakin.seeker.game.item.catalog;

import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import ru.homyakin.seeker.game.item.ItemCatalogService;
import ru.homyakin.seeker.game.item.database.ItemCatalogLifecycleDao;
import ru.homyakin.seeker.game.item.models.ItemObject;
import ru.homyakin.seeker.game.item.models.Modifier;

/** Stages the equipment catalog without overwriting another active database release. */
@Service
public class EquipmentReleaseCoordinator {
    private final EquipmentReleaseConfig config;
    private final ItemCatalogService itemCatalogService;
    private final ItemCatalogLifecycleDao lifecycleDao;

    public EquipmentReleaseCoordinator(
        EquipmentReleaseConfig config,
        ItemCatalogService itemCatalogService,
        ItemCatalogLifecycleDao lifecycleDao
    ) {
        this.config = config;
        this.itemCatalogService = itemCatalogService;
        this.lifecycleDao = lifecycleDao;
    }

    public LoadedEquipmentCatalog selectedCatalog() {
        return EquipmentCatalogLoader.loadValidated();
    }

    @Transactional
    public void prepare(List<ItemObject> previousItemObjects, List<Modifier> previousModifiers) {
        selectedCatalog();
        final var activeCodes = lifecycleDao.getActiveReleaseCodes();
        if (activeCodes.stream().anyMatch(code -> !ItemCatalogLifecycleDao.CURRENT_RELEASE_CODE.equals(code))) {
            throw new IllegalStateException(
                "Refusing to overwrite active catalogs %s; upgrades and rollback require an explicit procedure"
                    .formatted(activeCodes)
            );
        }
        itemCatalogService.stageRelease(previousItemObjects, previousModifiers);
        if (config.activateOnStartup()) {
            itemCatalogService.activateRelease();
        }
    }
}
