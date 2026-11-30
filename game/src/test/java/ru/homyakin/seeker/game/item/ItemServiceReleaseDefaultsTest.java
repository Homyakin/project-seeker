package ru.homyakin.seeker.game.item;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import ru.homyakin.seeker.game.item.catalog.EquipmentCatalogLoader;
import ru.homyakin.seeker.game.item.database.ItemDao;
import ru.homyakin.seeker.game.item.models.Item;
import ru.homyakin.seeker.game.item.models.ItemRarity;
import ru.homyakin.seeker.game.item.models.PersonageItem;
import ru.homyakin.seeker.game.personage.models.Characteristics;
import ru.homyakin.seeker.game.personage.models.PersonageId;

class ItemServiceReleaseDefaultsTest {
    @Test
    void suppliesTheSameDefaultsToItemsAndVisibleCharacteristics() {
        final var personage = PersonageId.from(1);
        final var dao = Mockito.mock(ItemDao.class);
        Mockito.when(dao.getEquippedByPersonageIds(Set.of(personage))).thenReturn(Map.of());
        final var service = service(dao);
        final var items = service.getEquippedItemsByPersonageIds(Set.of(personage)).get(personage);
        Assertions.assertEquals(7, items.size());
        Assertions.assertEquals(items, service.itemsWithDefaults(List.of()));
        Assertions.assertEquals(characteristics(items),
            service.getEquippedCharacteristicsByPersonageIds(Set.of(personage)).get(personage));
    }

    @Test
    void doesNotFillEitherHandUnderATwoHandedWeapon() {
        final var first = PersonageId.from(1);
        final var second = PersonageId.from(2);
        final var ids = Set.of(first, second);
        final var longbow = EquipmentCatalogLoader.loadValidated().itemObjects().stream()
            .filter(item -> item.code().equals("longbow")).findFirst().orElseThrow();
        final var equipped = new PersonageItem(
            77, 12, longbow, Optional.empty(), Optional.empty(), ItemRarity.COMMON,
            Optional.of(second), true, 10, 4
        );
        final var dao = Mockito.mock(ItemDao.class);
        Mockito.when(dao.getEquippedByPersonageIds(ids)).thenReturn(Map.of(second, List.of(equipped)));
        final var result = service(dao).getEquippedItemsByPersonageIds(ids);
        Assertions.assertEquals(7, result.get(first).size());
        Assertions.assertEquals(6, result.get(second).size());
        Assertions.assertTrue(result.get(second).contains(equipped.toItem()));
        Assertions.assertTrue(result.get(second).stream()
            .noneMatch(item -> item.object().code().equals("main-fists") || item.object().code().equals("off-fists")));
    }

    @Test
    void emptyBatchDoesNotInventPersonages() {
        final var dao = Mockito.mock(ItemDao.class);
        final var service = service(dao);
        Assertions.assertEquals(Map.of(), service.getEquippedItemsByPersonageIds(Set.of()));
        Assertions.assertEquals(Map.of(), service.getEquippedCharacteristicsByPersonageIds(Set.of()));
        Mockito.verifyNoInteractions(dao);
    }

    private static ItemService service(ItemDao dao) {
        return new ItemService(null, null, dao, null, null, new DefaultItemProvider());
    }

    private static Characteristics characteristics(List<Item> items) {
        return items.stream().map(Item::visibleCharacteristics)
            .collect(Characteristics::empty, Characteristics::add, Characteristics::add);
    }
}
