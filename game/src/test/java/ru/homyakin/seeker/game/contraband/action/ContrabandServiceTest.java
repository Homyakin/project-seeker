package ru.homyakin.seeker.game.contraband.action;

import io.vavr.control.Either;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import ru.homyakin.seeker.game.contraband.entity.Contraband;
import ru.homyakin.seeker.game.contraband.entity.ContrabandConfig;
import ru.homyakin.seeker.game.contraband.entity.ContrabandReward;
import ru.homyakin.seeker.game.contraband.entity.ContrabandStatus;
import ru.homyakin.seeker.game.contraband.entity.ContrabandStorage;
import ru.homyakin.seeker.game.contraband.entity.ContrabandTier;
import ru.homyakin.seeker.game.contraband.entity.FinderContrabandError;
import ru.homyakin.seeker.game.contraband.entity.ReceiverContrabandError;
import ru.homyakin.seeker.game.item.ItemService;
import ru.homyakin.seeker.game.item.errors.GenerateItemError;
import ru.homyakin.seeker.game.item.models.GenerateItemParams;
import ru.homyakin.seeker.game.item.models.Inventory;
import ru.homyakin.seeker.game.item.models.ItemRarity;
import ru.homyakin.seeker.game.item.models.PersonageItem;
import ru.homyakin.seeker.game.models.Money;
import ru.homyakin.seeker.game.personage.PersonageService;
import ru.homyakin.seeker.game.personage.models.Personage;
import ru.homyakin.seeker.game.personage.models.PersonageId;
import ru.homyakin.seeker.infrastructure.lock.InMemoryLockService;
import ru.homyakin.seeker.utils.ProbabilityPicker;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class ContrabandServiceTest {
    private final ContrabandStorage storage = mock(ContrabandStorage.class);
    private final ItemService items = mock(ItemService.class);
    private final PersonageService people = mock(PersonageService.class);
    private final ContrabandConfig config = new ContrabandConfig();
    private final ContrabandService service = new ContrabandService(
        storage, config, people, items, null, new InMemoryLockService()
    );
    private final PersonageId finder = new PersonageId(1);
    private final PersonageId receiver = new PersonageId(2);
    private final LocalDateTime now = LocalDateTime.now();
    private final Contraband chest = new Contraband(
        3L, ContrabandTier.EPIC, finder, Optional.empty(), ContrabandStatus.FOUND,
        now, now.plusHours(1), Optional.empty()
    );
    private final Inventory full = new Inventory(List.of(mock(PersonageItem.class)), 1);
    private final Inventory available = new Inventory(List.of(), 1);

    @Test
    void finderCanRetryAfterFreeingSpaceEvenForGoldReward() {
        when(storage.getById(chest.id())).thenReturn(Optional.of(chest));
        when(items.getPersonageItems(finder)).thenReturn(full, available);
        config.setFinderSuccessChancePercent(100);
        config.setRewards(Map.of(chest.tier(), new ProbabilityPicker<>(Map.of(new ContrabandReward.Gold(300), 100))));

        assertEquals(FinderContrabandError.BagFull.INSTANCE, service.forceOpen(chest.id(), finder).getLeft());
        verify(storage, never()).update(any());
        verify(storage, never()).countFinderFailedOpensSinceLastSuccess(finder);
        verifyNoInteractions(people);

        assertTrue(service.forceOpen(chest.id(), finder).isRight());
        verify(people).addMoney(finder, new Money(300));
        verify(storage).update(any());
    }

    @Test
    void receiverWithFullBagDoesNotSpendAttempt() {
        when(storage.getById(chest.id())).thenReturn(Optional.of(chest.withReceiver(receiver, chest.expiresAt())));
        when(items.getPersonageItems(receiver)).thenReturn(full);

        assertEquals(ReceiverContrabandError.BagFull.INSTANCE, service.openAsReceiver(chest.id(), receiver).getLeft());
        verify(storage, never()).update(any());
        verify(storage, never()).countReceiverFailedOpensSinceLastSuccess(receiver);
        verifyNoInteractions(people);
    }

    @Test
    void bagFillingDuringItemGenerationDoesNotGrantZeroGold() {
        when(storage.getById(chest.id())).thenReturn(Optional.of(chest));
        when(items.getPersonageItems(finder)).thenReturn(available);
        config.setFinderSuccessChancePercent(100);
        config.setRewards(Map.of(chest.tier(), new ProbabilityPicker<>(Map.of(
            new ContrabandReward.Item(ItemRarity.EPIC), 100
        ))));
        final var personage = mock(Personage.class);
        when(people.getByIdForce(finder)).thenReturn(personage);
        when(items.generateItemForPersonage(eq(personage), any(GenerateItemParams.class)))
            .thenReturn(Either.left(new GenerateItemError.NotEnoughSpace(mock(PersonageItem.class))));

        assertEquals(FinderContrabandError.BagFull.INSTANCE, service.forceOpen(chest.id(), finder).getLeft());
        verify(storage, never()).update(any());
    }

    @Test
    void saleDoesNotRequireBagSpace() {
        when(storage.getById(chest.id())).thenReturn(Optional.of(chest));

        assertTrue(service.sellToBlackMarket(chest.id(), finder).isRight());
        verifyNoInteractions(items);
    }
}
