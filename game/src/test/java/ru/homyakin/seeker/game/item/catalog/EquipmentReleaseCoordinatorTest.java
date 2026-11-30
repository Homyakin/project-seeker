package ru.homyakin.seeker.game.item.catalog;

import java.util.List;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import ru.homyakin.seeker.game.item.ItemCatalogService;
import ru.homyakin.seeker.game.item.database.ItemCatalogLifecycleDao;

class EquipmentReleaseCoordinatorTest {
    private final EquipmentReleaseConfig config = new EquipmentReleaseConfig();
    private final ItemCatalogService catalogService = Mockito.mock(ItemCatalogService.class);
    private final ItemCatalogLifecycleDao lifecycle = Mockito.mock(ItemCatalogLifecycleDao.class);
    private final EquipmentReleaseCoordinator coordinator = new EquipmentReleaseCoordinator(config, catalogService, lifecycle);

    @Test
    void preparationDoesNotActivateByDefault() {
        coordinator.prepare(List.of(), List.of());
        Mockito.verify(catalogService).stageRelease(List.of(), List.of());
        Mockito.verify(catalogService, Mockito.never()).activateRelease();
    }

    @Test
    void explicitActivationFollowsPreparation() {
        config.setActivateOnStartup(true);
        coordinator.prepare(List.of(), List.of());
        final var order = Mockito.inOrder(catalogService);
        order.verify(catalogService).stageRelease(List.of(), List.of());
        order.verify(catalogService).activateRelease();
    }

    @Test
    void anotherActiveDatabaseReleaseIsNotOverwritten() {
        Mockito.when(lifecycle.getActiveReleaseCodes()).thenReturn(List.of("previous-active-catalog"));
        Assertions.assertThrows(IllegalStateException.class, () -> coordinator.prepare(List.of(), List.of()));
        Mockito.verifyNoInteractions(catalogService);
    }

    @Test
    void activeCatalogCanBeRefreshedWithoutReactivation() {
        Mockito.when(lifecycle.getActiveReleaseCodes()).thenReturn(List.of(ItemCatalogLifecycleDao.CURRENT_RELEASE_CODE));
        coordinator.prepare(List.of(), List.of());
        Mockito.verify(catalogService).stageRelease(List.of(), List.of());
        Mockito.verify(catalogService, Mockito.never()).activateRelease();
    }
}
