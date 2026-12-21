package ru.himukai.multiversecards.bot;

import org.junit.jupiter.api.Test;
import org.telegram.telegrambots.meta.api.methods.AnswerCallbackQuery;
import org.telegram.telegrambots.meta.api.methods.send.SendMessage;
import org.telegram.telegrambots.meta.api.objects.CallbackQuery;
import org.telegram.telegrambots.meta.api.methods.updatingmessages.EditMessageText;
import org.telegram.telegrambots.meta.api.objects.Update;
import org.telegram.telegrambots.meta.api.objects.User;
import org.telegram.telegrambots.meta.api.objects.chat.Chat;
import org.telegram.telegrambots.meta.api.objects.message.Message;
import org.telegram.telegrambots.meta.api.objects.replykeyboard.InlineKeyboardMarkup;
import org.telegram.telegrambots.meta.exceptions.TelegramApiException;
import org.telegram.telegrambots.meta.generics.TelegramClient;
import ru.himukai.multiversecards.commands.DailyBonusCommand;
import ru.himukai.multiversecards.core.Command;
import ru.himukai.multiversecards.domain.player.CardCollection;
import ru.himukai.multiversecards.domain.player.Player;
import ru.himukai.multiversecards.domain.player.PlayerId;
import ru.himukai.multiversecards.service.DailyBonusService;
import ru.himukai.multiversecards.service.DailyBonusState;
import ru.himukai.multiversecards.service.PlayerRepository;
import ru.himukai.multiversecards.service.PlayerService;
import ru.himukai.multiversecards.core.CommandContext;
import ru.himukai.multiversecards.core.CommandDispatcher;
import ru.himukai.multiversecards.core.CommandRegistry;
import ru.himukai.multiversecards.core.Keyboard;
import ru.himukai.multiversecards.core.Response;

import java.lang.reflect.Proxy;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.ScheduledThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

class TelegramBotTest {
    @Test
    void playsFramesInOrderAndFallsBackToNewMessageWhenEditingFails() throws InterruptedException {
        var requests = new ArrayList<String>();
        TelegramClient client = (TelegramClient) Proxy.newProxyInstance(TelegramClient.class.getClassLoader(),
                new Class<?>[]{TelegramClient.class}, (proxy, method, args) -> {
                    if (args[0] instanceof SendMessage send) {
                        requests.add("send " + send.getText());
                        return Message.builder().messageId(requests.size()).build();
                    }
                    if (args[0] instanceof EditMessageText edit) {
                        requests.add("edit #" + edit.getMessageId() + " " + edit.getText());
                        if (edit.getText().equals("Раунд 1: HP 7")) throw new TelegramApiException("edit failed");
                        return true;
                    }
                    throw new AssertionError(method);
                });
        var dispatcher = new CommandDispatcher(new CommandRegistry().register(new Command() {
            public String name() { return "pve"; }
            public String description() { return "PvE"; }
            public Response execute(CommandContext context) {
                return Response.animatedUpdate(List.of("Старт: HP 10", "Раунд 1: HP 7", "Раунд 2: HP 0"),
                        1_400, 1_800, "Победа", Keyboard.NONE);
            }
        }));
        var timers = new ManualTimers();
        try (var executor = new KeyedExecutor(1);
             var bot = new TelegramBot(dispatcher, client, executor, null, null, null, timers)) {
            bot.consume(message(1, "/pve"));
            drain(executor);
            assertEquals(List.of("send Старт: HP 10"), requests);

            bot.consume(message(2, "/unknown"));
            drain(executor);
            assertTrue(requests.removeLast().contains("/unknown"));

            timers.runNext(1_400);
            drain(executor);
            timers.runNext(1_400);
            drain(executor);
            timers.runNext(1_800);
            drain(executor);

            assertEquals(List.of("send Старт: HP 10", "edit #1 Раунд 1: HP 7", "send Раунд 1: HP 7",
                    "edit #3 Раунд 2: HP 0", "edit #3 Победа"), requests);
            assertTrue(timers.tasks.isEmpty());
        }
    }

    @Test
    void reminderOpensDailyChoicesAndRepeatedCallbacksDoNotGrantAgain() throws InterruptedException {
        var sent = new ArrayList<SendMessage>();
        var callbacks = new ArrayList<String>();
        TelegramClient client = (TelegramClient) Proxy.newProxyInstance(TelegramClient.class.getClassLoader(),
                new Class<?>[]{TelegramClient.class}, (proxy, method, args) -> {
                    if (args[0] instanceof SendMessage send) {
                        sent.add(send);
                        return null;
                    }
                    if (args[0] instanceof AnswerCallbackQuery answer) {
                        callbacks.add(answer.getCallbackQueryId());
                        return true;
                    }
                    throw new AssertionError(method);
                });
        Instant now = Instant.parse("2026-12-17T00:00:00Z");
        Clock clock = Clock.fixed(now, ZoneOffset.UTC);
        var coins = new AtomicInteger();
        var spins = new AtomicInteger();
        var repository = (PlayerRepository) Proxy.newProxyInstance(PlayerRepository.class.getClassLoader(),
                new Class<?>[]{PlayerRepository.class}, (proxy, method, args) -> switch (method.getName()) {
                    case "dailyBonusState" -> coins.get() == 0 ? new DailyBonusState(true, now)
                            : new DailyBonusState(false, now.plusSeconds(86_400));
                    case "claimDailyBonus" -> coins.compareAndSet(0, ((Long) args[1]).intValue());
                    default -> throw new AssertionError(method);
                });
        var daily = new DailyBonusCommand(new DailyBonusService(repository, clock, () -> 25),
                chat -> { spins.incrementAndGet(); return 64; }, clock);
        var dispatcher = new CommandDispatcher(new CommandRegistry().register(daily));

        try (var executor = new KeyedExecutor(1);
             var bot = new TelegramBot(dispatcher, client, executor, null, null, null, new ManualTimers())) {
            bot.sendDailyBonusReminder(new PlayerId(1));
            var reminder = ((InlineKeyboardMarkup)
                    sent.getFirst().getReplyMarkup()).getKeyboard().getFirst().getFirst();
            assertEquals("Получить ежедневный бонус", reminder.getText());
            assertEquals("/daily", reminder.getCallbackData());

            bot.consume(callback("reminder", reminder.getCallbackData()));
            drain(executor);
            var gold = ((InlineKeyboardMarkup)
                    sent.getLast().getReplyMarkup()).getKeyboard().getFirst().getFirst();
            bot.consume(callback("gold", gold.getCallbackData()));
            bot.consume(callback("repeat", gold.getCallbackData()));
            bot.consume(callback("old-reminder", reminder.getCallbackData()));
            drain(executor);

            assertEquals(List.of("reminder", "gold", "repeat", "old-reminder"), callbacks);
            assertEquals(1, spins.get());
            assertEquals(200, coins.get());
            assertTrue(sent.get(2).getText().contains("Начислено 200"));
            assertTrue(sent.get(3).getText().contains("бонус ещё не готов"));
            assertTrue(sent.get(4).getText().contains("бонус ещё не готов"));
        }
    }

    @Test
    void registrationConfirmationOffersFirstBonus() throws InterruptedException {
        var sent = new ArrayList<SendMessage>();
        var client = (TelegramClient) Proxy.newProxyInstance(TelegramClient.class.getClassLoader(),
                new Class<?>[]{TelegramClient.class}, (proxy, method, args) -> {
                    sent.add((SendMessage) args[0]);
                    return null;
                });
        var players = new PlayerService() {
            public Optional<Player> find(PlayerId id) { return Optional.empty(); }
            public Player start(PlayerId id, String name) { return new Player(id, name, 0, new CardCollection()); }
            public Optional<Player> rename(PlayerId id, String name) { throw new AssertionError(); }
        };
        var dispatcher = new CommandDispatcher(new CommandRegistry());
        try (var executor = new KeyedExecutor(1);
             var bot = new TelegramBot(dispatcher, client, executor, players, null, null, new ManualTimers())) {
            bot.consume(message(1, "/start"));
            bot.consume(message(1, "Имя"));
            drain(executor);
            var confirmation = sent.get(1);
            assertTrue(confirmation.getText().contains("Приятно познакомиться, Имя"));
            var markup = (InlineKeyboardMarkup) confirmation.getReplyMarkup();
            assertEquals("/daily", markup.getKeyboard().getFirst().getFirst().getCallbackData());
        }
    }

    private static Update callback(String id, String data) {
        var update = new Update();
        var message = message(1, "Кнопка").getMessage();
        var callback = new CallbackQuery();
        callback.setId(id);
        callback.setFrom(message.getFrom());
        callback.setData(data);
        callback.setMessage(message);
        update.setCallbackQuery(callback);
        return update;
    }

    private static Update message(long user, String text) {
        var update = new Update();
        update.setMessage(Message.builder().chat(Chat.builder().id(user).type("private").build())
                .from(User.builder().id(user).firstName("Игрок").isBot(false).build()).text(text).build());
        return update;
    }

    private static void drain(KeyedExecutor executor) throws InterruptedException {
        var done = new CountDownLatch(1);
        executor.submit(1, done::countDown);
        assertTrue(done.await(5, TimeUnit.SECONDS));
    }

    private static final class ManualTimers extends ScheduledThreadPoolExecutor {
        private record Task(Runnable action, long millis) {}
        private final ArrayDeque<Task> tasks = new ArrayDeque<>();

        private ManualTimers() {
            super(1);
        }

        @Override
        public ScheduledFuture<?> schedule(Runnable command, long delay, TimeUnit unit) {
            tasks.addLast(new Task(command, unit.toMillis(delay)));
            return null;
        }

        private void runNext(long expectedMillis) {
            Task task = tasks.removeFirst();
            assertEquals(expectedMillis, task.millis());
            task.action().run();
        }
    }
}
