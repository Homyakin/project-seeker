package ru.homyakin.seeker.locale.anomaly;

import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import ru.homyakin.seeker.game.event.anomaly.action.AnomalyService;
import ru.homyakin.seeker.game.event.anomaly.entity.AnomalyError;
import ru.homyakin.seeker.locale.Language;
import ru.homyakin.seeker.locale.LocalizationInitializer;

class AnomalyLocalizationTest {
    @BeforeAll
    static void initLocalization() {
        LocalizationInitializer.initLocale();
    }

    @Test
    void menuShowsRemainingStartsAndScannerCapacity() {
        final var available = AnomalyLocalization.menu(Language.RU, new AnomalyService.DailyStarts(3, 1), true);
        final var exhausted = AnomalyLocalization.menu(Language.RU, new AnomalyService.DailyStarts(3, 3), true);

        Assertions.assertTrue(available.contains("2/3"), available);
        Assertions.assertTrue(available.contains("можно выходить"), available);
        Assertions.assertTrue(exhausted.contains("0/3"), exhausted);
        Assertions.assertTrue(exhausted.contains("копит силу"), exhausted);
    }

    @Test
    void dailyLimitMessagesDistinguishTheGroupFromThePlayer() {
        final var group = AnomalyLocalization.error(Language.RU, AnomalyError.DailyStartLimitReached.INSTANCE);
        final var player = AnomalyLocalization.error(Language.RU, AnomalyError.AlreadyParticipatedToday.INSTANCE);

        Assertions.assertTrue(group.contains("Группа"), group);
        Assertions.assertTrue(player.contains("Вы уже ходили"), player);
    }
}
