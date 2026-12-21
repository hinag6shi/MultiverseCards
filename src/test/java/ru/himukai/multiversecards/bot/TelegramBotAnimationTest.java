package ru.himukai.multiversecards.bot;

import org.junit.jupiter.api.Test;
import org.telegram.telegrambots.meta.api.methods.send.SendMessage;
import org.telegram.telegrambots.meta.api.methods.updatingmessages.EditMessageText;
import org.telegram.telegrambots.meta.api.objects.Update;
import org.telegram.telegrambots.meta.api.objects.User;
import org.telegram.telegrambots.meta.api.objects.chat.Chat;
import org.telegram.telegrambots.meta.api.objects.message.Message;
import org.telegram.telegrambots.meta.exceptions.TelegramApiException;
import org.telegram.telegrambots.meta.generics.TelegramClient;
import ru.himukai.multiversecards.core.Command;
import ru.himukai.multiversecards.core.CommandContext;
import ru.himukai.multiversecards.core.CommandDispatcher;
import ru.himukai.multiversecards.core.CommandRegistry;
import ru.himukai.multiversecards.core.Keyboard;
import ru.himukai.multiversecards.core.Response;

import java.lang.reflect.Proxy;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.ScheduledThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

class TelegramBotAnimationTest {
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
