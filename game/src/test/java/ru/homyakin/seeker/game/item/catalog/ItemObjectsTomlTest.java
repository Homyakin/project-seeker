package ru.homyakin.seeker.game.item.catalog;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import ru.homyakin.seeker.game.item.models.AttackType;
import ru.homyakin.seeker.game.item.models.ItemAttack;
import ru.homyakin.seeker.game.item.models.ItemObject;

class ItemObjectsTomlTest {
    @Test
    void Given_AttackParts_When_LoadingCatalog_Then_PreservesRangesAndImpact() {
        final var object = loadSingleObject("""
            [[item]]
            code = "composite_staff"
            slots = ["MAIN_HAND", "OFF_HAND"]
            health = 0
            critChance = 4
            dodgeChance = 1
            critMultiplier = 0.10
            speed = 24
            baseThreat = 4
            impact = 7

            [[item.attacks]]
            attackType = "MAGICAL"
            minRange = 1
            maxRange = 4
            attack = 360

            [[item.attacks]]
            attackType = "MAGICAL"
            minRange = 3
            maxRange = 4
            attack = 120
            """);

        Assertions.assertEquals(
            List.of(
                new ItemAttack(AttackType.MAGICAL, 1, 4, 360),
                new ItemAttack(AttackType.MAGICAL, 3, 4, 120)
            ),
            object.attacks()
        );
        Assertions.assertEquals(7, object.impact());
    }

    private static ItemObject loadSingleObject(String toml) {
        final var objects = load(toml).itemObjects();
        Assertions.assertEquals(1, objects.size());
        return objects.getFirst();
    }

    private static ItemObjectsToml load(String toml) {
        try (final var stream = new ByteArrayInputStream(toml.getBytes(StandardCharsets.UTF_8))) {
            return ItemObjectsToml.load(stream);
        } catch (java.io.IOException e) {
            throw new IllegalStateException(e);
        }
    }
}
