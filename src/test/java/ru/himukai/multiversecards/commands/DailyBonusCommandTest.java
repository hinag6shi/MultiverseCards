package ru.himukai.multiversecards.commands;

import org.junit.jupiter.api.Test;
import ru.himukai.multiversecards.core.CommandContext;
import ru.himukai.multiversecards.domain.card.TemplateId;
import ru.himukai.multiversecards.domain.card.UpgradePayment;
import ru.himukai.multiversecards.domain.card.UpgradeStat;
import ru.himukai.multiversecards.domain.player.OwnedCard;
import ru.himukai.multiversecards.domain.player.Player;
import ru.himukai.multiversecards.domain.player.PlayerId;
import ru.himukai.multiversecards.service.DailyBonusService;
import ru.himukai.multiversecards.service.DailyBonusState;
import ru.himukai.multiversecards.service.PlayerRepository;
import ru.himukai.multiversecards.service.SlotMachine;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

class DailyBonusCommandTest {
    private static final Instant NOW = Instant.parse("2026-03-04T05:06:07Z");

    @Test
    void showsTwoChoicesInOneRowAndSpinsOptionDoesNotConsumeBonus() {
        FakeRepository repository = new FakeRepository();
        AtomicInteger spins = new AtomicInteger();
        DailyBonusCommand command = command(repository, chat -> { spins.incrementAndGet(); return 64; });

        var menu = command.execute(new CommandContext("tg:44", List.of()));
        var placeholder = command.execute(new CommandContext("tg:44", List.of("spins")));

        assertEquals("/daily gold", menu.keyboard().rows().get(0).get(0).commandText());
        assertEquals(2, menu.keyboard().rows().get(0).size());
        assertEquals(0, placeholder.keyboard().rows().size());
        assertEquals(0, spins.get());
        assertTrue(repository.available);
    }

    @Test
    void goldChoiceSendsSlotAndReturnsSeparateResultText() {
        FakeRepository repository = new FakeRepository();
        AtomicInteger chat = new AtomicInteger();
        DailyBonusCommand command = command(repository, id -> { chat.set((int) id); return 64; });

        var result = command.execute(new CommandContext("tg:44", List.of("gold"), 987));

        assertEquals(987, chat.get());
        assertEquals("Поздравляю! Начислено 200 золотых коинов.\nСледующий бонус будет доступен через 24 часа.",
                result.text());
        assertFalse(repository.available);
        assertEquals(200, repository.balance);
    }

    private static DailyBonusCommand command(FakeRepository repository, SlotMachine slots) {
        Clock clock = Clock.fixed(NOW, ZoneOffset.UTC);
        return new DailyBonusCommand(new DailyBonusService(repository, clock, () -> 25), slots, clock);
    }

    private static final class FakeRepository implements PlayerRepository {
        boolean available = true;
        long balance;
        Instant next = NOW.plusSeconds(86400);
        public Optional<Player> find(PlayerId id) { return Optional.empty(); }
        public void save(Player player) { }
        public boolean grantStarterSetOnce(PlayerId id, Collection<OwnedCard> cards) { return false; }
        public boolean upgradeCard(PlayerId id, TemplateId card, UpgradeStat stat, UpgradePayment payment,
                                   int expected, int max, long gold, int shards) { return false; }
        public boolean convertDuplicateToShards(PlayerId id, TemplateId card, int shards) { return false; }
        public DailyBonusState dailyBonusState(PlayerId id, Instant now) {
            if (!available && !now.isBefore(next)) available = true;
            return new DailyBonusState(available, next);
        }
        public boolean claimDailyBonus(PlayerId id, long coins, Instant now) {
            if (!available) return false;
            available = false; balance += coins; next = now.plusSeconds(86400); return true;
        }
    }
}
