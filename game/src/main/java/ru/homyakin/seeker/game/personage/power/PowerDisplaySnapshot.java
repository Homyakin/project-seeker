package ru.homyakin.seeker.game.personage.power;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import java.util.List;
import java.util.Optional;
import ru.homyakin.seeker.game.item.models.Item;

/** Presentation-only snapshot taken before temporary combat effects are applied. */
@JsonIgnoreProperties("version")
public record PowerDisplaySnapshot(int value) {
    public PowerDisplaySnapshot {
        if (value < 0) {
            throw new IllegalArgumentException("Non-negative power is required");
        }
    }

    public static PowerDisplaySnapshot forItems(List<Item> items) {
        return new PowerDisplaySnapshot(PowerDisplayService.displayedValue(items));
    }

    public static Optional<PowerDisplaySnapshot> forEquipment(List<Item> items) {
        if (items.isEmpty() || items.stream().anyMatch(item -> item.object().code() == null)) {
            return Optional.empty();
        }
        try {
            return Optional.of(forItems(items));
        } catch (IllegalArgumentException | ArithmeticException _) {
            return Optional.empty();
        }
    }
}
