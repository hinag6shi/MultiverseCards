package ru.himukai.multiversecards.service;

import org.junit.jupiter.api.Test;
import ru.himukai.multiversecards.domain.card.TemplateId;
import ru.himukai.multiversecards.domain.card.UpgradePayment;
import ru.himukai.multiversecards.domain.card.UpgradeStat;
import ru.himukai.multiversecards.domain.player.OwnedCard;
import ru.himukai.multiversecards.domain.player.Player;
import ru.himukai.multiversecards.domain.player.PlayerId;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Collection;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;

class DailyBonusServiceTest {
    private static final PlayerId ID = new PlayerId(81);
    private static final Instant NOW = Instant.parse("2026-01-02T03:04:05Z");

    @Test
    void mapsTelegramSlotOutcomesToAgreedRewards() {
        assertEquals(200, DailyBonusService.rewardFor(64, 21));
        assertEquals(100, DailyBonusService.rewardFor(1, 21));
        assertEquals(75, DailyBonusService.rewardFor(22, 21));
        assertEquals(50, DailyBonusService.rewardFor(43, 21));
        assertEquals(21, DailyBonusService.rewardFor(2, 21));
    }

    @Test
    void onlyClaimsWhenAvailableAndCooldownStartsAtClaim() {
        FakeRepository repository = new FakeRepository();
        repository.available = true;
        var service = new DailyBonusService(repository, Clock.fixed(NOW, ZoneOffset.UTC), () -> 30);

        var result = service.claimGold(ID, 2);

        assertTrue(result.claimed());
        assertEquals(30, result.coins());
        assertEquals(NOW.plusSeconds(86400), repository.nextAvailable);
        assertFalse(repository.available);
        assertFalse(service.claimGold(ID, 64).claimed());
    }

    @Test
    void rejectsInvalidDiceValueAndFallbackReward() {
        assertThrows(IllegalArgumentException.class, () -> DailyBonusService.rewardFor(65, 20));
        assertThrows(IllegalArgumentException.class, () -> DailyBonusService.rewardFor(1, 19));
    }

    private static final class FakeRepository implements PlayerRepository {
        boolean available;
        Instant nextAvailable = NOW.plusSeconds(86400);
        long balance;
        public Optional<Player> find(PlayerId id) { return Optional.empty(); }
        public void save(Player player) { }
        public boolean grantStarterSetOnce(PlayerId id, Collection<OwnedCard> cards) { return false; }
        public boolean upgradeCard(PlayerId id, TemplateId card, UpgradeStat stat, UpgradePayment payment,
                                   int expected, int max, long gold, int shards) { return false; }
        public boolean convertDuplicateToShards(PlayerId id, TemplateId card, int shards) { return false; }
        public DailyBonusState dailyBonusState(PlayerId id, Instant now) {
            if (!available && !now.isBefore(nextAvailable)) available = true;
            return new DailyBonusState(available, nextAvailable);
        }
        public boolean claimDailyBonus(PlayerId id, long coins, Instant now) {
            if (!available || balance > Long.MAX_VALUE - coins) return false;
            balance += coins;
            available = false;
            nextAvailable = now.plusSeconds(86400);
            return true;
        }
    }
}
