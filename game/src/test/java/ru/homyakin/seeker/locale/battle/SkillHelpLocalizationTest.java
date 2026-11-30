package ru.homyakin.seeker.locale.battle;

import java.util.List;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import ru.homyakin.seeker.game.battle.skill.active_impl.ActiveEnum;
import ru.homyakin.seeker.locale.Language;
import ru.homyakin.seeker.locale.LocalizationInitializer;
import ru.homyakin.seeker.locale.help.HelpLocalization;

class SkillHelpLocalizationTest {
    @BeforeAll
    static void initLocalization() {
        LocalizationInitializer.initLocale();
    }

    @Test
    void everySkillHasARealGeneralDescriptionWithoutAnExampleRank() {
        Assertions.assertEquals(15, ActiveEnum.values().length);
        for (final var language : List.of(Language.RU, Language.ES)) {
            for (final var skill : ActiveEnum.values()) {
                final var description = BattleLocalization.skillGeneralDescription(language, skill);
                final var help = HelpLocalization.battleSkill(language, skill);
                Assertions.assertNotNull(description, skill.name());
                Assertions.assertFalse(description.isBlank(), skill.name());
                Assertions.assertTrue(help.contains(description), skill.name());
                Assertions.assertFalse(help.contains("${"), help);
                Assertions.assertFalse(help.contains("null"), help);
                Assertions.assertFalse(description.contains("оч.)"), description);
                Assertions.assertFalse(description.contains("пример"), description);
                Assertions.assertFalse(description.contains("версии"), description);
            }
        }
    }

    @Test
    void mobileChanceAndPenetrationAreExplainedInBothLanguages() {
        for (final var language : List.of(Language.RU, Language.ES)) {
            final var mobile = HelpLocalization.battleSkill(language, ActiveEnum.HIT_AND_RUN);
            final var penetration = HelpLocalization.battleSkill(language, ActiveEnum.PENETRATION);
            Assertions.assertTrue(mobile.contains("один раз за собственный ход проверяет шанс"));
            Assertions.assertTrue(mobile.contains("зависящий от очков умения"));
            Assertions.assertTrue(mobile.contains("дальностью +1"));
            Assertions.assertTrue(mobile.contains("перезарядка не начинается"));
            Assertions.assertTrue(penetration.contains("ещё на две обычные попытки"));
            Assertions.assertTrue(penetration.contains("без повторного дополнительного урона"));
        }
    }

    @Test
    void spanishFallbackPreservesEveryGeneralDescription() {
        for (final var skill : ActiveEnum.values()) {
            Assertions.assertEquals(BattleLocalization.skillGeneralDescription(Language.RU, skill),
                BattleLocalization.skillGeneralDescription(Language.ES, skill));
        }
    }
}
