package ru.himukai.multiversecards.bot;

import okhttp3.OkHttpClient;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.telegram.telegrambots.client.okhttp.OkHttpTelegramClient;
import org.telegram.telegrambots.longpolling.util.LongPollingSingleThreadUpdateConsumer;
import org.telegram.telegrambots.meta.api.methods.AnswerCallbackQuery;
import org.telegram.telegrambots.meta.api.methods.send.SendMessage;
import org.telegram.telegrambots.meta.api.methods.send.SendPhoto;
import org.telegram.telegrambots.meta.api.methods.updatingmessages.DeleteMessage;
import org.telegram.telegrambots.meta.api.methods.updatingmessages.EditMessageText;
import org.telegram.telegrambots.meta.api.objects.InputFile;
import org.telegram.telegrambots.meta.api.objects.Update;
import org.telegram.telegrambots.meta.api.objects.replykeyboard.InlineKeyboardMarkup;
import org.telegram.telegrambots.meta.api.objects.replykeyboard.buttons.InlineKeyboardButton;
import org.telegram.telegrambots.meta.api.objects.replykeyboard.buttons.InlineKeyboardRow;
import org.telegram.telegrambots.meta.api.objects.message.Message;
import org.telegram.telegrambots.meta.api.objects.message.MaybeInaccessibleMessage;
import org.telegram.telegrambots.meta.generics.TelegramClient;
import ru.himukai.multiversecards.core.Button;
import ru.himukai.multiversecards.core.CommandDispatcher;
import ru.himukai.multiversecards.core.Keyboard;
import ru.himukai.multiversecards.core.Response;
import ru.himukai.multiversecards.domain.player.Player;
import ru.himukai.multiversecards.domain.player.PlayerId;
import ru.himukai.multiversecards.service.PlayerService;
import ru.himukai.multiversecards.dialogue.DialogueEvent;
import ru.himukai.multiversecards.dialogue.DialogueMachine;
import ru.himukai.multiversecards.dialogue.DialogueSessionStore;
import ru.himukai.multiversecards.dialogue.DialogueState;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;

public final class TelegramBot implements LongPollingSingleThreadUpdateConsumer, AutoCloseable {

    private static final Logger log = LoggerFactory.getLogger(TelegramBot.class);

    private static final String USER_ID_PREFIX = "tg:";
    /** Telegram принимает не больше 64 байт в callback_data */
    private static final int MAX_CALLBACK_DATA_BYTES = 64;
    private static final String NOT_MODIFIED = "message is not modified";
    private static final long NAME_WAIT_SECONDS = 30;

    private final CommandDispatcher dispatcher;
    private final TelegramClient client;
    private final KeyedExecutor executor;
    private final PlayerService players;
    private final DialogueMachine dialogue;
    private final DialogueSessionStore dialogueSessions;
    private final ConcurrentHashMap<Long, PendingName> pendingNames = new ConcurrentHashMap<>();
    private final Set<Long> animatedBattles = ConcurrentHashMap.newKeySet();
    private final ScheduledExecutorService scheduler;

    public TelegramBot(String botToken, CommandDispatcher dispatcher, OkHttpClient httpClient,
                       KeyedExecutor executor, PlayerService players) {
        this(botToken, dispatcher, httpClient, executor, players, null, null);
    }

    public TelegramBot(String botToken, CommandDispatcher dispatcher, OkHttpClient httpClient,
                       KeyedExecutor executor, PlayerService players,
                       DialogueMachine dialogue, DialogueSessionStore dialogueSessions) {
        this(dispatcher, new OkHttpTelegramClient(httpClient, botToken), executor, players, dialogue, dialogueSessions,
                Executors.newSingleThreadScheduledExecutor(runnable -> {
                    Thread thread = new Thread(runnable, "telegram-timers");
                    thread.setDaemon(true);
                    return thread;
                }));
    }

    TelegramBot(CommandDispatcher dispatcher, TelegramClient client, KeyedExecutor executor, PlayerService players,
                DialogueMachine dialogue, DialogueSessionStore dialogueSessions, ScheduledExecutorService scheduler) {
        this.dispatcher = dispatcher;
        this.client = client;
        this.scheduler = scheduler;
        this.executor = executor;
        this.players = players;
        this.dialogue = dialogue;
        this.dialogueSessions = dialogueSessions;
    }

    public void sendDailyBonusReminder(PlayerId playerId) {
        sendNew(String.valueOf(playerId.value()),
                "Ежедневный бонус доступен!", dailyBonusMarkup());
    }

    private InlineKeyboardMarkup dailyBonusMarkup() {
        return toMarkup(new Keyboard(List.of(List.of(Button.command("Получить ежедневный бонус", "daily")))));
    }

    /**
     * Long polling приносит сюда апдейты, а мы раскладываем их по очередям игроков
     * БД и запросы к Telegram уже выполняются внутри очереди
     * Команды одного игрока идут по порядку, разные игроки могут обрабатываться параллельно
     */
    @Override
    public void consume(Update update) {
        if (update.hasCallbackQuery()) {
            var query = update.getCallbackQuery();
            var message = query.getMessage();

            long userId = query.getFrom().getId();
            String queryId = query.getId();
            String data = query.getData();

            // Confirm before enqueueing the player action. A long-running action
            // (for example the animated PvE battle) must not expire the callback.
            answerCallback(queryId);
            executor.submit(userId, () -> {
                if (data != null && message != null) {
                    reply(
                            message.getChatId(),
                            userId,
                            data,
                            message
                    );
                }
            });

        } else if (update.hasMessage() && update.getMessage().hasText()) {
            var message = update.getMessage();

            if (message.getFrom() != null) {
                long userId = message.getFrom().getId();
                long chatId = message.getChatId();
                String text = message.getText();

                executor.submit(userId, () ->
                        reply(chatId, userId, text, null)
                );
            }
        }
    }

    /**
     * @param sourceMessage сообщение, с которого пришёл callback; null для обычного сообщения
     */
    private void reply(long chatId, long userId, String text,
                       MaybeInaccessibleMessage sourceMessage) {
        if (isCommand(text, "/cancel")) {
            cancelNameWait(userId);
            if (dialogue != null) {
                var result = dialogue.dispatch(userId, new DialogueEvent.Cancel());
                sendNew(String.valueOf(chatId), result.message(), null);
                return;
            }
        }
        if (isCommand(text, "/help") && dialogueSessions != null) {
            var session = dialogueSessions.find(userId).orElse(null);
            if (session != null && (session.state() == DialogueState.AWAITING_REGISTRATION_NAME
                    || session.state() == DialogueState.AWAITING_RENAME)) {
                sendNew(String.valueOf(chatId), dialogue.dispatch(userId, new DialogueEvent.Help()).message(), null);
                return;
            }
        }
        if (isStartCommand(text)) {
            Player player = players.find(new PlayerId(userId)).orElse(null);
            if (player == null) {
                beginNameWait(chatId, userId, false);
                return;
            }
            cancelNameWait(userId);
        }

        PendingName pending = pendingNames.get(userId);
        if (pending == null && dialogueSessions != null && !text.strip().startsWith("/")) {
            var session = dialogueSessions.find(userId).orElse(null);
            if (session != null && (session.state() == DialogueState.AWAITING_REGISTRATION_NAME
                    || session.state() == DialogueState.AWAITING_RENAME)) {
                boolean rename = session.state() == DialogueState.AWAITING_RENAME;
                long remaining = session.expiresAt() == null ? NAME_WAIT_SECONDS
                        : Math.max(1, java.time.Duration.between(java.time.Instant.now(), session.expiresAt()).toSeconds());
                PendingName restored = new PendingName(chatId,
                        System.currentTimeMillis() + TimeUnit.SECONDS.toMillis(remaining), rename);
                pendingNames.put(userId, restored);
                restored.timeout = scheduler.schedule(
                        () -> executor.submit(userId, () -> expireNameWait(userId, restored)), remaining, TimeUnit.SECONDS);
                pending = restored;
            }
        }
        if (pending != null && !text.strip().startsWith("/")) {
            acceptName(userId, pending, text);
            return;
        }

        if (!text.strip().startsWith("/") && players.find(new PlayerId(userId)).isEmpty()) {
            sendNew(String.valueOf(chatId), "Сначала запусти /start, затем отправь имя в течение 30 секунд.", null);
            return;
        }

        if (isCommand(text, "/name") && text.strip().split("\\s+").length == 1) {
            beginNameWait(chatId, userId, true);
            return;
        }

        if (animatedBattles.contains(userId) && isCommand(text, "/pve")) {
            sendNew(String.valueOf(chatId), "Дождись результата текущего боя.", null);
            return;
        }

        Response response = dispatcher.handle(USER_ID_PREFIX + userId, text, chatId);
        String chat = String.valueOf(chatId);
        InlineKeyboardMarkup markup = toMarkup(response.keyboard());

        if (!response.animationFrames().isEmpty()) {
            animateResponse(chat, userId, sourceMessage, response, markup);
            return;
        }

        if (isStartCommand(text)) {
            sendNew(chat, response.text(), markup);
            Response menu = dispatcher.handle(USER_ID_PREFIX + userId, "/menu", chatId);
            sendNew(chat, menu.text(), toMarkup(menu.keyboard()));
            return;
        }

        boolean update = response.renderMode() == Response.RenderMode.UPDATE
                && sourceMessage != null;

        if (response.photoResource() != null) {
            // Нельзя заменить текстовое сообщение фотографией или одну фотографию другой.
            // Удаляем старое сообщение и отправляем новое с нужным изображением.
            if (update) {
                deleteSourceMessage(chat, sourceMessage);
            }
            sendPhoto(chat, response.text(), response.photoResource(), markup);
            return;
        }

        if (update && sourceMessage instanceof Message message) {
            // Текст можно редактировать только в текстовом сообщении.
            if (message.hasText() && tryEdit(chat, message, response.text(), markup)) {
                return;
            }

            // Фотографию нельзя превратить в текст через EditMessageText.
            // Также удаляем исходное сообщение, если обычное редактирование не удалось.
            deleteSourceMessage(chat, sourceMessage);
        }

        sendNew(chat, response.text(), markup);
    }

    private void animateResponse(String chatId, long userId, MaybeInaccessibleMessage sourceMessage,
                                 Response response, InlineKeyboardMarkup finalMarkup) {
        animatedBattles.add(userId);
        String firstFrame = response.animationFrames().getFirst();
        Message target;
        if (sourceMessage instanceof Message source && source.getFrom() != null
                && source.getFrom().getIsBot() && source.hasText()
                && tryEdit(chatId, source, firstFrame, null)) {
            target = source;
        } else {
            if (sourceMessage instanceof Message source && source.getFrom() != null && source.getFrom().getIsBot()) {
                deleteSourceMessage(chatId, source);
            }
            target = sendNewMessage(chatId, firstFrame, null);
        }
        scheduleFrame(chatId, userId, response, finalMarkup, target, 1);
    }

    private void scheduleFrame(String chatId, long userId, Response response, InlineKeyboardMarkup finalMarkup,
                               Message target, int index) {
        boolean finished = index == response.animationFrames().size();
        int delay = finished ? response.animationResultDelayMillis() : response.animationDelayMillis();
        if (scheduler.isShutdown()) return;
        try {
            scheduler.schedule(() -> executor.submit(userId, () -> {
                if (scheduler.isShutdown()) return;
                String text = finished ? response.text() : response.animationFrames().get(index);
                InlineKeyboardMarkup markup = finished ? finalMarkup : null;
                Message updated = target != null && tryEdit(chatId, target, text, markup)
                        ? target : sendNewMessage(chatId, text, markup);
                if (finished) animatedBattles.remove(userId);
                else scheduleFrame(chatId, userId, response, finalMarkup, updated, index + 1);
            }), delay, TimeUnit.MILLISECONDS);
        } catch (RejectedExecutionException e) {
            if (!scheduler.isShutdown()) throw e;
        }
    }

    private void beginNameWait(long chatId, long userId, boolean rename) {
        if (dialogue != null && dialogueSessions != null) {
            var session = dialogueSessions.find(userId).orElse(null);
            if (rename) {
                if (session == null || session.state() == DialogueState.IDLE) {
                    dialogue.dispatch(userId, new DialogueEvent.Start());
                    dialogue.dispatch(userId, new DialogueEvent.Text("registered"));
                    session = dialogueSessions.find(userId).orElse(null);
                }
                if (session != null && session.state() == DialogueState.REGISTERED) {
                    dialogue.dispatch(userId, new DialogueEvent.Callback(session.revision(), "rename"));
                }
            } else if (!rename) {
                dialogue.dispatch(userId, new DialogueEvent.Start());
            }
        }
        cancelNameWait(userId);
        PendingName pending = new PendingName(chatId, System.currentTimeMillis() + TimeUnit.SECONDS.toMillis(NAME_WAIT_SECONDS), rename);
        pendingNames.put(userId, pending);
        pending.timeout = scheduler.schedule(
                () -> executor.submit(userId, () -> expireNameWait(userId, pending)),
                NAME_WAIT_SECONDS, TimeUnit.SECONDS);
        String prompt = rename ? "Как теперь к тебе обращаться? Отправь новое имя отдельным сообщением."
                : "Привет! 😊 Добро пожаловать в Multiverse Cards 🃏\n"
                + "Как мне к тебе обращаться? Отправь имя отдельным сообщением в течение 30 секунд.";
        sendNew(String.valueOf(chatId), prompt, null);
    }

    private void acceptName(long userId, PendingName pending, String rawName) {
        if (System.currentTimeMillis() >= pending.deadlineMillis) {
            expireNameWait(userId, pending);
            return;
        }
        String name = rawName.strip();
        if (name.isBlank()) {
            sendNew(String.valueOf(pending.chatId), "Имя пустое. Отправь имя в течение оставшегося времени.", null);
            return;
        }
        if (!pendingNames.remove(userId, pending)) {
            return;
        }
        if (pending.timeout != null) {
            pending.timeout.cancel(false);
        }
        if (pending.rename) {
            if (dialogue != null) dialogue.dispatch(userId, new DialogueEvent.Text(name));
            players.rename(new PlayerId(userId), name).ifPresentOrElse(player ->
                            sendNew(String.valueOf(pending.chatId), "Хорошо, " + escapeHtml(player.name())
                                    + "! Буду так к тебе обращаться.", null),
                    () -> sendNew(String.valueOf(pending.chatId), "Игрок не найден. Запусти /start.", null));
            return;
        }
        if (dialogue != null) dialogue.dispatch(userId, new DialogueEvent.Text(name));
        Player player = players.start(new PlayerId(userId), name);
        sendNew(String.valueOf(pending.chatId), "Приятно познакомиться, " + escapeHtml(player.name()) + "! ✨\n"
                + "Стартовый набор выдан! Посмотреть: /cards", dailyBonusMarkup());
        Response menu = dispatcher.handle(USER_ID_PREFIX + userId, "/menu", pending.chatId);
        sendNew(String.valueOf(pending.chatId), menu.text(), toMarkup(menu.keyboard()));
    }

    private void expireNameWait(long userId, PendingName pending) {
        if (pendingNames.remove(userId, pending)) {
            sendNew(String.valueOf(pending.chatId), "30 секунд истекли. Запусти /start заново и отправь имя.", null);
        }
    }

    private void cancelNameWait(long userId) {
        PendingName pending = pendingNames.remove(userId);
        if (pending != null && pending.timeout != null) {
            pending.timeout.cancel(false);
        }
    }

    private static boolean isStartCommand(String text) {
        String first = text.strip().split("\\s+", 2)[0].split("@", 2)[0];
        return first.equalsIgnoreCase("/start");
    }

    private static boolean isCommand(String text, String command) {
        String first = text.strip().split("\\s+", 2)[0].split("@", 2)[0];
        return first.equalsIgnoreCase(command);
    }

    private static String escapeHtml(String text) {
        return text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }

    private static final class PendingName {
        private final long chatId;
        private final long deadlineMillis;
        private final boolean rename;
        private volatile ScheduledFuture<?> timeout;

        private PendingName(long chatId, long deadlineMillis, boolean rename) {
            this.chatId = chatId;
            this.deadlineMillis = deadlineMillis;
            this.rename = rename;
        }
    }

    /** @return true, если сообщение успешно отредактировано или уже содержит нужный текст */
    private boolean tryEdit(
            String chatId, Message sourceMessage, String text, InlineKeyboardMarkup markup) {
        try {
            client.execute(EditMessageText.builder()
                    .chatId(chatId)
                    .messageId(sourceMessage.getMessageId())
                    .text(text)
                    .parseMode("HTML")
                    .replyMarkup(markup)
                    .build());
            return true;
        } catch (Exception e) {
            if (e.getMessage() != null && e.getMessage().contains(NOT_MODIFIED)) {
                return true;
            }

            log.warn(
                    "Не удалось отредактировать сообщение {} в чате {}, заменяю его новым",
                    sourceMessage.getMessageId(),
                    chatId,
                    e
            );
            return false;
        }
    }

    private boolean deleteSourceMessage(String chatId, MaybeInaccessibleMessage sourceMessage) {
        if (!(sourceMessage instanceof Message message)) {
            return false;
        }

        try {
            client.execute(DeleteMessage.builder()
                    .chatId(chatId)
                    .messageId(message.getMessageId())
                    .build());
            return true;
        } catch (Exception e) {
            log.warn(
                    "Не удалось удалить исходное сообщение {} в чате {}",
                    message.getMessageId(),
                    chatId,
                    e
            );
            return false;
        }
    }

    private void sendNew(String chatId, String text, InlineKeyboardMarkup markup) {
        sendNewMessage(chatId, text, markup);
    }

    private Message sendNewMessage(String chatId, String text, InlineKeyboardMarkup markup) {
        try {
            SendMessage message = SendMessage.builder()
                    .chatId(chatId)
                    .text(text)
                    .parseMode("HTML")
                    .replyMarkup(markup)
                    .build();

            return client.execute(message);
        } catch (Exception e) {
            log.error("Не удалось отправить ответ в чат {}", chatId, e);
            return null;
        }
    }

    private void sendPhoto(String chatId, String caption, String resource, InlineKeyboardMarkup markup) {
        try (InputStream input = TelegramBot.class.getClassLoader().getResourceAsStream(resource)) {
            if (input == null) {
                log.error("Не найден ресурс изображения {}", resource);
                sendNew(chatId, caption, null);
                return;
            }
            String filename = resource.substring(resource.lastIndexOf('/') + 1);
            client.execute(SendPhoto.builder()
                    .chatId(chatId)
                    .photo(new InputFile(input, filename))
                    .caption(caption)
                    .parseMode("HTML")
                    .replyMarkup(markup)
                    .build());
        } catch (Exception e) {
            log.error("Не удалось отправить изображение {} в чат {}", resource, chatId, e);
        }
    }

    private InlineKeyboardMarkup toMarkup(Keyboard keyboard) {
        List<InlineKeyboardRow> rows = keyboard.rows().stream()
                .map(row -> row.stream().filter(this::fitsCallbackData).map(TelegramBot::toInline).toList())
                .filter(row -> !row.isEmpty())
                .map(InlineKeyboardRow::new)
                .toList();
        return rows.isEmpty() ? null : InlineKeyboardMarkup.builder().keyboard(rows).build();
    }

    private boolean fitsCallbackData(Button button) {
        boolean fits = button.commandText().getBytes(StandardCharsets.UTF_8).length <= MAX_CALLBACK_DATA_BYTES;
        if (!fits) {
            log.warn("Кнопка «{}» пропущена: команда длиннее {} байт", button.label(), MAX_CALLBACK_DATA_BYTES);
        }
        return fits;
    }

    private static InlineKeyboardButton toInline(Button button) {
        return InlineKeyboardButton.builder().text(button.label()).callbackData(button.commandText()).build();
    }

    private void answerCallback(String callbackQueryId) {
        try {
            client.execute(AnswerCallbackQuery.builder().callbackQueryId(callbackQueryId).build());
        } catch (Exception e) {
            log.warn("Не удалось ответить на нажатие кнопки {}", callbackQueryId, e);
        }
    }

    @Override
    public void close() {
        scheduler.shutdownNow();
        pendingNames.clear();
        animatedBattles.clear();
    }
}
