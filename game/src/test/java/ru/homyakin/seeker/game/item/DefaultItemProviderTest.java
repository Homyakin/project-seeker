package ru.homyakin.seeker.game.item;

import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import ru.homyakin.seeker.game.item.catalog.EquipmentCatalogLoader;
import ru.homyakin.seeker.game.item.models.ItemRarity;
import ru.homyakin.seeker.game.personage.models.PersonageSlot;

class DefaultItemProviderTest {
    @Test
    void suppliesOneImmutableCompleteSetOfCatalogDefaults() {
        final var actual = new DefaultItemProvider().defaultsBySlot();
        final var expected = EquipmentCatalogLoader.loadValidated().defaultItems().stream()
            .collect(Collectors.toMap(object -> object.slots().iterator().next(), Function.identity()));
        Assertions.assertEquals(Set.of(PersonageSlot.values()), actual.keySet());
        for (final var entry : actual.entrySet()) {
            Assertions.assertEquals(expected.get(entry.getKey()), entry.getValue().object());
            Assertions.assertEquals(ItemRarity.COMMON, entry.getValue().rarity());
            Assertions.assertEquals(0, entry.getValue().enhanceLevel());
            Assertions.assertTrue(entry.getValue().modifier().isEmpty());
        }
        Assertions.assertEquals(120, actual.get(PersonageSlot.MAIN_HAND).itemAttacks().getFirst().attack());
        Assertions.assertEquals(60, actual.get(PersonageSlot.OFF_HAND).itemAttacks().getFirst().attack());
        Assertions.assertSame(actual, new DefaultItemProvider().defaultsBySlot());
        Assertions.assertThrows(UnsupportedOperationException.class, () -> actual.clear());
    }
}
