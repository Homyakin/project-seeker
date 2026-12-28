package ru.homyakin.seeker.locale.battle;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import ru.homyakin.seeker.game.battle.BattlePersonage;
import ru.homyakin.seeker.game.battle.Position;
import ru.homyakin.seeker.game.battle.skill.active_impl.ActiveEnum;
import ru.homyakin.seeker.game.battle.skill.scaling.NonNegativeRational;
import ru.homyakin.seeker.game.battle.skill.scaling.ScalingCooldowns;
import ru.homyakin.seeker.game.battle.skill.scaling.ScalingSkillMath;
import ru.homyakin.seeker.game.battle.skill.SkillType;
import ru.homyakin.seeker.game.item.models.AttackType;
import ru.homyakin.seeker.game.item.models.DefenseType;
import ru.homyakin.seeker.game.item.models.Item;
import ru.homyakin.seeker.game.item.models.ItemRarity;
import ru.homyakin.seeker.game.item.models.Modifier;
import ru.homyakin.seeker.locale.Language;
import ru.homyakin.seeker.locale.LocalizationInitializer;

class BattleLocalizationTest {
    @BeforeAll
    static void initLocalization() {
        LocalizationInitializer.initLocale();
    }

    @Test
    void fixedNpcSkillDescriptionUsesItsTemplate() {
        assertEquals(
            "• Двойная атака (II, 3 оч.): После попадания с шансом 50% наносит 15 дополнительного урона",
            BattleLocalization.skillDescription(Language.RU, ActiveEnum.DOUBLE_ATTACK, 3, SkillType.FIXED)
        );
    }

    @Test
    void generalHelpDescribesTheActualGuardAndPenetrationRules() {
        final var guard = BattleLocalization.skillGeneralDescription(Language.RU, ActiveEnum.GUARD);
        final var penetration = BattleLocalization.skillGeneralDescription(Language.RU, ActiveEnum.PENETRATION);
        assertTrue(guard.contains("ровно на одну линию позади"));
        assertTrue(penetration.contains("ещё на две обычные попытки"));
        assertFalse(guard.contains("версии"));
        assertFalse(penetration.contains("версии"));
    }

    @Test
    void allSkillsShowExpectedEffectsForEveryPoint() {
        assertEquals(15, ActiveEnum.values().length);
        for (final var skill : ActiveEnum.values()) {
            for (int points = 1; points <= 9; points++) {
                final var description = BattleLocalization.skillDescription(Language.RU, skill, points);
                assertFalse(description.contains("${"), skill + " p=" + points);
                assertScalingValue(skill, points, description);
            }
        }
    }

    @Test
    void accumulationExplainsBonusDamageAndMisses() {
        assertEquals(
            "• Накопление (V, 8 оч.): Каждая четвёртая обычная атака при попадании наносит дополнительно "
                + "107,1% от силы атаки основного типа. Промахи тоже учитываются при накоплении. "
                + "Если четвёртая атака промахнулась, заряд сгорает.",
            description(ActiveEnum.ACCUMULATION, 8)
        );
    }

    @Test
    void cooldownDescriptionsFollowCurrentSchedules() {
        for (int points = 1; points <= 9; points++) {
            assertTrue(description(ActiveEnum.HIT_AND_RUN, points).contains("перезарядка: 8"));
        }
        assertTrue(description(ActiveEnum.GUARD, 3).contains("5↔6 (сначала 5)"));
        assertTrue(description(ActiveEnum.GUARD, 5).contains("4↔5 (сначала 4)"));
        assertTrue(description(ActiveEnum.PENETRATION, 7).contains("3↔4 (сначала 3)"));
    }

    @Test
    void ninthPointShowsEighthPointEffectAndExcessWarning() {
        for (final var skill : ActiveEnum.values()) {
            final var text = description(skill, 9);
            assertScalingValue(skill, 8, text);
            assertTrue(text.contains("Учитываются только 8 из 9 очков"));
        }
    }

    @Test
    void mobileSkillExplainsChanceAndPenetrationExplainsFollowUps() {
        for (int points = 1; points <= 9; points++) {
            final var mobile = description(ActiveEnum.HIT_AND_RUN, points);
            assertTrue(mobile.contains("с шансом " + ScalingSkillMath.hitAndRunChance(points) / 100 + "%"));
            assertTrue(mobile.contains("один раз за собственный ход"));
            assertTrue(mobile.contains("дальностью +1"));
            assertTrue(mobile.contains("при неудачной проверке действует обычная дальность"));
            assertTrue(mobile.contains("без начала перезарядки"));
            assertTrue(description(ActiveEnum.PENETRATION, points).contains("ещё на 2 обычные попытки"));
        }
    }

    @Test
    void spanishFallbackPreservesTheCurrentDescriptions() {
        for (final var skill : ActiveEnum.values()) {
            for (int points = 1; points <= 9; points++) {
                assertEquals(description(skill, points), BattleLocalization.skillDescription(Language.ES, skill, points));
            }
        }
    }

    @Test
    void battleStatsUsesTheCombatantsSkillSnapshot() {
        final var personage = new BattlePersonage(
            baseItems(), Position.FRONT, Map.of(ActiveEnum.HIT_AND_RUN, 4, ActiveEnum.PENETRATION, 4)
        );
        final var stats = BattleLocalization.battleStats(Language.ES, personage, List.of());
        assertTrue(stats.contains(description(ActiveEnum.HIT_AND_RUN, 4)));
        assertTrue(stats.contains(description(ActiveEnum.PENETRATION, 4)));
        assertFalse(stats.contains("${"));
    }

    private static String description(ActiveEnum skill, int points) {
        return BattleLocalization.skillDescription(Language.RU, skill, points);
    }

    private static void assertScalingValue(
        ActiveEnum skill,
        int points,
        String description
    ) {
        final var multiplier = ScalingSkillMath.multiplier(points);
        final var expected = switch (skill) {
            case COUNTER_ATTACK -> percent(multiplier, 30) + "% своей атаки";
            case THORNS -> exact(multiplier.multiply(5).divide(NonNegativeRational.of(4)))
                + "% максимального здоровья и "
                + fraction(multiplier.divide(NonNegativeRational.of(6)))
                + " атаки ближнего боя";
            case DOUBLE_ATTACK -> coefficientPercent(points, 100) + "% сохранённой атаки";
            case BERSERK -> "базовую атаку на " + percent(multiplier, 25) + "%";
            case HIT_AND_RUN -> cooldown(ScalingCooldowns.hitAndRun(points).orElseThrow());
            case BLEEDING -> percent(multiplier, 25) + "% сохранённой атаки в ход";
            case KNOCKBACK, RETREAT -> "с шансом " + percent(multiplier, 50) + "%";
            case SELF_HEAL -> "восстанавливает " + percent(multiplier, 5) + "% максимального здоровья";
            case PRECISE_STRIKE -> percent(multiplier, 60) + "% сохранённой атаки";
            case FEINT -> percent(multiplier, 50) + "% своей атаки";
            case GUARD -> cooldown(
                ScalingCooldowns.guardOrPenetration(points).orElseThrow()
            );
            case PENETRATION -> coefficientPercent(points, 12) + "% сохранённой атаки";
            case ACCUMULATION -> List.of("28,6", "42,9", "53,6", "64,3", "75", "85,7", "96,4", "107,1")
                .get(ScalingSkillMath.effectivePoints(points) - 1) + "% от силы атаки основного типа";
            case TEMPO_BREAK -> "При силе воздействия 100 — до " + ScalingSkillMath.roundHalfUpToInt(
                NonNegativeRational.of(
                    ScalingSkillMath.multiplierNumerator(points) * 100L,
                    5
                )
            );
        };
        assertTrue(
            description.contains(expected),
            () -> skill + " p=" + points + ": " + description
        );
    }

    private static String cooldown(ScalingCooldowns.CooldownSchedule schedule) {
        if (schedule.alternates()) {
            return schedule.firstCooldown()
                + "↔"
                + schedule.secondCooldown()
                + " (сначала "
                + schedule.firstCooldown()
                + ")";
        }
        return Integer.toString(schedule.firstCooldown());
    }

    private static String percent(NonNegativeRational multiplier, int basePercent) {
        return exact(multiplier.multiply(basePercent));
    }

    private static String coefficientPercent(int points, int denominator) {
        return mixedNumber(NonNegativeRational.of(
            ScalingSkillMath.multiplierNumerator(points) * 100L,
            denominator
        ));
    }

    private static String exact(NonNegativeRational value) {
        return new BigDecimal(value.numerator())
            .divide(new BigDecimal(value.denominator()))
            .stripTrailingZeros()
            .toPlainString()
            .replace('.', ',');
    }

    private static String fraction(NonNegativeRational value) {
        if (value.denominator().equals(BigInteger.ONE)) {
            return value.numerator().toString();
        }
        return value.numerator() + "/" + value.denominator();
    }

    private static String mixedNumber(NonNegativeRational value) {
        final var parts = value.numerator().divideAndRemainder(value.denominator());
        if (parts[1].signum() == 0) {
            return parts[0].toString();
        }
        final var remainder = parts[1] + "/" + value.denominator();
        if (parts[0].signum() == 0) {
            return remainder;
        }
        return parts[0] + " " + remainder;
    }

    private static List<Item> baseItems() {
        return List.of(
            Item.weapon(
                AttackType.SLASH,
                1,
                100,
                new Modifier(ActiveEnum.DOUBLE_ATTACK),
                ItemRarity.COMMON
            ),
            Item.armor(
                DefenseType.CLOTH,
                20,
                1_000,
                new Modifier(ActiveEnum.THORNS),
                ItemRarity.COMMON
            ),
            Item.stats(10, 5, 0.5, 100, 10)
        );
    }
}
