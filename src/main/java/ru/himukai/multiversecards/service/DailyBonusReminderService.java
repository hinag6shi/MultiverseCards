package ru.himukai.multiversecards.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import ru.himukai.multiversecards.domain.player.PlayerId;

import java.time.Clock;
import java.util.Objects;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

/** Периодически отправляет личное напоминание о доступном ежедневном бонусе. */
public final class DailyBonusReminderService implements AutoCloseable {
    private static final Logger log = LoggerFactory.getLogger(DailyBonusReminderService.class);

    private final PlayerRepository repository;
    private final Clock clock;
    private final Consumer<PlayerId> sendReminder;
    private final ScheduledExecutorService scheduler;

    public DailyBonusReminderService(PlayerRepository repository, Clock clock, Consumer<PlayerId> sendReminder) {
        this.repository = Objects.requireNonNull(repository);
        this.clock = Objects.requireNonNull(clock);
        this.sendReminder = Objects.requireNonNull(sendReminder);
        this.scheduler = Executors.newSingleThreadScheduledExecutor(runnable -> {
            Thread thread = new Thread(runnable, "daily-bonus-reminders");
            thread.setDaemon(true);
            return thread;
        });
    }

    public void start() {
        scheduler.scheduleWithFixedDelay(this::notifyAvailableBonuses, 0, 1, TimeUnit.MINUTES);
    }

    void notifyAvailableBonuses() {
        for (PlayerId playerId : repository.reserveDailyBonusReminders(clock.instant())) {
            try {
                sendReminder.accept(playerId);
            } catch (RuntimeException e) {
                log.warn("Не удалось отправить напоминание об ежедневном бонусе игроку {}", playerId.value(), e);
            }
        }
    }

    @Override
    public void close() {
        scheduler.shutdownNow();
    }
}
