package ru.himukai.multiversecards.service;

import org.junit.jupiter.api.Test;
import ru.himukai.multiversecards.domain.player.PlayerId;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;

class DailyBonusReminderServiceTest {
    @Test
    void sendsOneReminderToEachReservedPlayer() {
        AtomicInteger sends = new AtomicInteger();
        PlayerRepository repository = new ReminderRepository();
        var service = new DailyBonusReminderService(repository,
                Clock.fixed(Instant.parse("2026-12-16T12:00:00Z"), ZoneOffset.UTC),
                ignored -> sends.incrementAndGet());

        service.notifyAvailableBonuses();

        assertEquals(2, sends.get());
        service.close();
    }

    private static final class ReminderRepository implements PlayerRepository {
        @Override public Optional<ru.himukai.multiversecards.domain.player.Player> find(PlayerId id) {
            return Optional.empty();
        }
        @Override public void save(ru.himukai.multiversecards.domain.player.Player player) { }
        @Override public boolean grantStarterSetOnce(PlayerId id, Collection<ru.himukai.multiversecards.domain.player.OwnedCard> cards) {
            return false;
        }
        @Override public boolean upgradeCard(PlayerId playerId, ru.himukai.multiversecards.domain.card.TemplateId cardId,
                                             ru.himukai.multiversecards.domain.card.UpgradeStat stat,
                                             ru.himukai.multiversecards.domain.card.UpgradePayment payment,
                                             int expectedLevel, int maxLevel, long goldCost, int shardCost) {
            return false;
        }
        @Override public boolean convertDuplicateToShards(PlayerId playerId,
                                                           ru.himukai.multiversecards.domain.card.TemplateId cardId,
                                                           int shardAmount) { return false; }
        @Override public List<PlayerId> reserveDailyBonusReminders(Instant now) {
            return List.of(new PlayerId(101), new PlayerId(202));
        }
    }
}
