package ru.homyakin.seeker.telegram.command.common.help;

import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.Mockito;
import org.telegram.telegrambots.meta.api.methods.updatingmessages.EditMessageText;
import ru.homyakin.seeker.game.battle.skill.ActiveSkillCatalogProvider;
import ru.homyakin.seeker.game.battle.skill.active_impl.ActiveEnum;
import ru.homyakin.seeker.game.item.models.ModifierType;
import ru.homyakin.seeker.game.personage.models.PersonageId;
import ru.homyakin.seeker.game.personage.models.PersonageSlot;
import ru.homyakin.seeker.locale.Language;
import ru.homyakin.seeker.locale.LocalizationInitializer;
import ru.homyakin.seeker.locale.battle.BattleLocalization;
import ru.homyakin.seeker.telegram.TelegramSender;
import ru.homyakin.seeker.telegram.group.GroupTgService;
import ru.homyakin.seeker.telegram.user.UserService;
import ru.homyakin.seeker.telegram.user.models.User;
import ru.homyakin.seeker.telegram.user.models.UserId;

class SelectHelpCatalogTest {
    private final UserService users = Mockito.mock(UserService.class);
    private final TelegramSender sender = Mockito.mock(TelegramSender.class);
    private final ActiveSkillCatalogProvider catalog = new ActiveSkillCatalogProvider();

    @BeforeAll
    static void initLocalization() {
        LocalizationInitializer.initLocale();
    }

    @Test
    void helpListsAllCurrentSkillsWithTheirSlots() {

        final var texts = allPages();

        Assertions.assertEquals(15, texts.split("<b>", -1).length - 1);
        for (final var skill : ActiveEnum.values()) {
            Assertions.assertTrue(texts.contains("<b>" + BattleLocalization.skillName(Language.RU, skill) + "</b>"), texts);
        }
        Assertions.assertTrue(texts.contains("ровно на одну линию позади"), texts);
        Assertions.assertTrue(texts.contains("ещё на две обычные попытки"), texts);
        Assertions.assertTrue(texts.contains("основного типа атаки"), texts);
        Assertions.assertFalse(texts.contains("В начале хода с шансом"), texts);
        Assertions.assertFalse(texts.contains("— Для:"), texts);
        Assertions.assertFalse(texts.contains("${"), texts);

        final var snapshot = catalog.snapshot();
        Assertions.assertEquals(Set.of(PersonageSlot.OFF_HAND, PersonageSlot.BODY), snapshot.slotsFor(ActiveEnum.GUARD));
        Assertions.assertEquals(ModifierType.DEFENSE, snapshot.typeFor(ActiveEnum.GUARD));
        Assertions.assertTrue(snapshot.sortedSkills(Set.of(PersonageSlot.OFF_HAND, PersonageSlot.BODY)).contains(ActiveEnum.GUARD));
        Assertions.assertFalse(snapshot.sortedSkills(Set.of(PersonageSlot.MAIN_HAND)).contains(ActiveEnum.GUARD));
    }

    private String allPages() {
        final var user = new User(UserId.from(1), true, Language.RU, PersonageId.from(1), Optional.empty());
        Mockito.when(users.forceGetFromPrivate(user.id())).thenReturn(user);
        final var executor = new SelectHelpExecutor(users, Mockito.mock(GroupTgService.class), sender, catalog);
        for (int page = 0; page < 3; page++) {
            executor.execute(new SelectHelp(1, 1, true, HelpSection.BATTLE_SKILLS.name(), page, Set.of()));
        }
        final var messages = ArgumentCaptor.forClass(EditMessageText.class);
        Mockito.verify(sender, Mockito.times(3)).send(messages.capture());
        return String.join("\n", messages.getAllValues().stream().map(EditMessageText::getText).toList());
    }
}
