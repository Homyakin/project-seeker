package ru.homyakin.seeker.game.item;

import java.util.Map;
import org.springframework.stereotype.Component;
import ru.homyakin.seeker.game.item.models.DefaultItems;
import ru.homyakin.seeker.game.item.models.Item;
import ru.homyakin.seeker.game.personage.models.PersonageSlot;

/** Supplies the same free-slot equipment throughout the game. */
@Component
public final class DefaultItemProvider {
    public Map<PersonageSlot, Item> defaultsBySlot() {
        return DefaultItems.itemsBySlot();
    }
}
