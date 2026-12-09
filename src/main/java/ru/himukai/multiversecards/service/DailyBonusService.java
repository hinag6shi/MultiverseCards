package ru.himukai.multiversecards.service;

import ru.himukai.multiversecards.domain.player.PlayerId;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Objects;
import java.util.function.IntSupplier;

public final class DailyBonusService {
    private static final long COOLDOWN_SECONDS = 24 * 60 * 60;
    private final PlayerRepository repository;
    private final Clock clock;
    private final IntSupplier fallbackCoins;

    public DailyBonusService(PlayerRepository repository, Clock clock, IntSupplier fallbackCoins) {
        this.repository = Objects.requireNonNull(repository);
        this.clock = Objects.requireNonNull(clock);
        this.fallbackCoins = Objects.requireNonNull(fallbackCoins);
    }

    public DailyBonusState state(PlayerId id) { return repository.dailyBonusState(id, clock.instant()); }

    public ClaimResult claimGold(PlayerId id, int telegramValue) {
        int reward = rewardFor(telegramValue, fallbackCoins.getAsInt());
        Instant now = clock.instant();
        if (!repository.claimDailyBonus(id, reward, now)) return new ClaimResult(false, reward);
        return new ClaimResult(true, reward);
    }

    public static int rewardFor(int telegramValue, int fallback) {
        if (telegramValue < 1 || telegramValue > 64) throw new IllegalArgumentException("🎰 value должен быть от 1 до 64");
        if (fallback < 20 || fallback > 40) throw new IllegalArgumentException("Случайная награда должна быть от 20 до 40");
        return switch (telegramValue) {
            case 64 -> 200; // 7️⃣ 7️⃣ 7️⃣
            case 1 -> 100;  // BAR BAR BAR
            case 22 -> 75;  // тройная ягодная комбинация; по договорённости считается вишнями
            case 43 -> 50;  // 🍋 🍋 🍋
            default -> fallback;
        };
    }

    public static String remaining(Duration duration) {
        long seconds = Math.max(0, duration.getSeconds());
        long hours = seconds / 3600;
        long minutes = seconds % 3600 / 60;
        long remainder = seconds % 60;
        if (hours > 0) return hours + " ч " + minutes + " мин";
        if (minutes > 0) return minutes + " мин " + remainder + " сек";
        return remainder + " сек";
    }

    public record ClaimResult(boolean claimed, int coins) { }
}
