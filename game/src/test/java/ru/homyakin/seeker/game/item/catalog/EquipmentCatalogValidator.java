package ru.homyakin.seeker.game.item.catalog;

import java.util.EnumSet;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.function.Function;
import ru.homyakin.seeker.game.item.models.Item;
import ru.homyakin.seeker.game.item.models.ItemObject;
import ru.homyakin.seeker.game.item.models.ItemRarity;
import ru.homyakin.seeker.game.item.models.Modifier;
import ru.homyakin.seeker.game.item.modifier.ModifierCompatibility;
import ru.homyakin.seeker.game.item.storm.ItemEnhancementDelta;
import ru.homyakin.seeker.game.personage.models.PersonageSlot;
import ru.homyakin.seeker.locale.WordForm;

/** Test-only checks for equipment data and progression, without a fixed catalog inventory. */
public final class EquipmentCatalogValidator {
    private static final int MAX_ATTACK_RANGE = 4;
    private static final int MAX_VALIDATION_LEVEL = 21;
    private static final int GROWING_BASE_DIVISOR = 60;

    private EquipmentCatalogValidator() {
    }

    public static void validate(LoadedEquipmentCatalog catalog) {
        if (catalog == null) {
            throw new IllegalArgumentException("Loaded catalog must be specified");
        }
        validateUniqueCodes(catalog.itemObjects(), ItemObject::code, "item object");
        validateUniqueCodes(catalog.modifiers(), Modifier::code, "modifier");
        validateUniqueCodes(catalog.defaultItems(), ItemObject::code, "default item");
        final var allItemCodes = new HashSet<String>();
        catalog.itemObjects().forEach(item -> allItemCodes.add(item.code()));
        for (final var item : catalog.defaultItems()) {
            require(allItemCodes.add(item.code()), "Item and default item codes overlap: " + item.code());
        }
        catalog.itemObjects().forEach(EquipmentCatalogValidator::validateItemObject);
        catalog.defaultItems().forEach(EquipmentCatalogValidator::validateItemObject);
        catalog.modifiers().forEach(EquipmentCatalogValidator::validateModifier);
        validateDefaultItemSlots(catalog.defaultItems());
        validateCompatibility(catalog.itemObjects(), catalog.modifiers());
    }

    private static void validateItemObject(ItemObject item) {
        require(item.code() != null && !item.code().isBlank(), "Item object code must be specified");
        require(!item.slots().isEmpty(), "Item object must occupy a slot: " + item.code());
        require(item.health() >= 0, "Health must be non-negative: " + item.code());
        validateGrowingBase(item.health(), "health", item.code());
        require(item.critChance() >= 0 && item.critChance() <= 100,
            "Critical chance must be in 0..100: " + item.code());
        require(item.dodgeChance() >= 0 && item.dodgeChance() < 100,
            "Dodge chance must be in 0..99: " + item.code());
        require(Double.isFinite(item.critMultiplier()) && item.critMultiplier() >= 0,
            "Critical multiplier bonus must be finite and non-negative: " + item.code());
        require(item.speed() >= 0, "Speed must be non-negative: " + item.code());
        require(item.baseThreat() >= 0, "Base threat must be non-negative: " + item.code());
        require(item.impact() >= 0, "Impact must be non-negative: " + item.code());
        require(!item.locales().isEmpty(), "Item object locales must be specified: " + item.code());
        item.validateLocale();
        item.locales().forEach((language, locale) -> {
            require(locale != null, "Missing item locale for " + item.code() + " and " + language);
            require(locale.text() != null && !locale.text().isBlank(), "Empty item text for " + item.code());
            require(locale.form() != null, "Missing item word form for " + item.code());
        });
        for (final var attack : item.attacks()) {
            require(attack.maxRange() <= MAX_ATTACK_RANGE, "Attack range exceeds four: " + item.code());
            validateGrowingBase(attack.attack(), "attack", item.code());
        }
        item.defense().ifPresent(defense -> {
            require(defense.defenseType() != null, "Defense type must be specified: " + item.code());
            validateGrowingBase(defense.defense(), "defense", item.code());
        });
        validateProgression(item);
    }

    private static void validateGrowingBase(int value, String field, String code) {
        require(value == 0 || value >= GROWING_BASE_DIVISOR,
            "%s must be zero or at least 60: %s".formatted(field, code));
        require(value % GROWING_BASE_DIVISOR == 0,
            "%s must be divisible by 60: %s".formatted(field, code));
    }

    private static void validateProgression(ItemObject item) {
        for (int level = 0; level <= MAX_VALIDATION_LEVEL; level++) {
            new Item(item, Optional.empty(), ItemRarity.COMMON, level).visibleCharacteristics();
            if (level == MAX_VALIDATION_LEVEL) {
                continue;
            }
            final var delta = ItemEnhancementDelta.next(item, level);
            if (item.health() > 0) {
                require(delta.health().orElseThrow() > 0, "Health must grow at every validated level: " + item.code());
            }
            require(delta.attacks().stream().allMatch(attack -> attack.attack() > 0),
                "Attack must grow at every validated level: " + item.code());
            require(delta.defense().map(defense -> defense.defense() > 0).orElse(true),
                "Defense must grow at every validated level: " + item.code());
        }
    }

    private static void validateModifier(Modifier modifier) {
        require(modifier.code() != null && !modifier.code().isBlank(), "Modifier code must be specified");
        require(modifier.activeEnum() != null, "Modifier skill must be specified: " + modifier.code());
        require(modifier.type() != null, "Modifier type must be specified: " + modifier.code());
        require(!modifier.availableOnSlots().isEmpty(), "Modifier slots must be specified: " + modifier.code());
        require(!modifier.locales().isEmpty(), "Modifier locales must be specified: " + modifier.code());
        modifier.validateLocale();
        modifier.locales().forEach((language, locale) -> {
            require(locale != null && locale.form() != null,
                "Missing modifier forms for " + modifier.code() + " and " + language);
            final var forms = locale.form();
            final var requiredForms = WordForm.languageRequiredForms(language);
            final boolean complete = requiredForms.map(forms.keySet()::containsAll).orElse(false);
            require(complete || forms.containsKey(WordForm.WITHOUT),
                "Incomplete modifier forms for " + modifier.code() + " and " + language);
            forms.forEach((form, text) -> require(text != null && !text.isBlank(),
                "Empty modifier form " + form + " for " + modifier.code()));
        });
    }

    private static void validateDefaultItemSlots(List<ItemObject> defaultItems) {
        final var slots = EnumSet.noneOf(PersonageSlot.class);
        for (final var item : defaultItems) {
            require(item.slots().size() == 1, "Default item must occupy one slot: " + item.code());
            require(slots.add(item.slots().iterator().next()), "Duplicate default item slot: " + item.code());
        }
        require(slots.equals(EnumSet.allOf(PersonageSlot.class)), "Default equipment must cover every slot");
    }

    private static void validateCompatibility(List<ItemObject> items, List<Modifier> modifiers) {
        for (final var item : items) {
            for (final var slot : item.slots()) {
                require(modifiers.stream().anyMatch(modifier -> ModifierCompatibility.isCompatible(item, modifier, slot)),
                    "No compatible modifier for item %s in slot %s".formatted(item.code(), slot));
            }
        }
    }

    private static <T> void validateUniqueCodes(List<T> values, Function<T, String> code, String type) {
        final var unique = new HashSet<String>();
        for (final var value : values) {
            require(unique.add(code.apply(value)), "Duplicate " + type + " code: " + code.apply(value));
        }
    }

    private static void require(boolean condition, String message) {
        if (!condition) {
            throw new IllegalStateException(message);
        }
    }
}
