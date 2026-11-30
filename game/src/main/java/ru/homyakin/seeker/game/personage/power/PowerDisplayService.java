package ru.homyakin.seeker.game.personage.power;

import java.util.List;
import java.util.Optional;
import org.springframework.stereotype.Service;
import ru.homyakin.seeker.game.item.models.Item;

/** Converts permanent equipment power to the shared profile and report display scale. */
@Service
public class PowerDisplayService {
    public static final double DISPLAY_SCALE = 1_271_759_375.0 / 383_571_429_696.0;
    public static final List<String> REFERENCE_ITEM_CODES = List.of(
        "sword", "shield", "breastplate", "leather_chausses", "boots", "leather_helm", "leather_gloves"
    );

    public int value(List<Item> items) {
        return displayedValue(items);
    }

    public static int displayedValue(List<Item> items) {
        final var value = ReferencePowerCalculator.calculate(items, DISPLAY_SCALE).displayed();
        final var rounded = Math.round(value);
        if (rounded < 0 || rounded > Integer.MAX_VALUE) {
            throw new ArithmeticException("Displayed power is outside the supported integer range: " + value);
        }
        return (int) rounded;
    }

    public Optional<String> battleReportValue(Optional<PowerDisplaySnapshot> snapshot) {
        return snapshot.map(value -> Integer.toString(value.value()));
    }
}
