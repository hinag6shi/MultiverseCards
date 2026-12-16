package ru.himukai.multiversecards.dialogue;

import java.time.Duration;
import java.time.Instant;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;

/** Declarative FSM: transition behavior is registered by a (state,event type) key. */
public final class DialogueMachine {
    private static final Duration REGISTRATION_TIMEOUT = Duration.ofSeconds(30);
    private final DialogueSessionStore sessions;
    private final Map<TransitionKey, DialogueTransition> transitions;

    public DialogueMachine(DialogueSessionStore sessions) {
        this.sessions = Objects.requireNonNull(sessions);
        this.transitions = buildTransitions();
    }

    public DialogueOutcome dispatch(long userId, DialogueEvent event) {
        Objects.requireNonNull(event);
        DialogueSession current = sessions.find(userId).orElseGet(() ->
                new DialogueSession(userId, DialogueState.IDLE, Map.of(), 0, null));
        if (current.expiresAt() != null && current.expiresAt().isBefore(Instant.now())
                && current.state() == DialogueState.AWAITING_REGISTRATION_NAME) {
            current = new DialogueSession(userId, DialogueState.IDLE, Map.of(), current.revision(), null);
        }
        if (event instanceof DialogueEvent.Callback callback && callback.revision() != current.revision()) {
            return new DialogueOutcome(current, "Эта кнопка устарела. Открой раздел заново.", false);
        }
        DialogueTransition transition = transitions.get(new TransitionKey(current.state(), event.getClass()));
        if (transition == null) {
            return new DialogueOutcome(current, hint(current.state()), false);
        }
        DialogueOutcome result = transition.apply(current, event);
        if (result.accepted()) sessions.save(result.session());
        return result;
    }

    private Map<TransitionKey, DialogueTransition> buildTransitions() {
        Map<TransitionKey, DialogueTransition> table = new HashMap<>();
        register(table, DialogueState.IDLE, DialogueEvent.Start.class, (s, e) -> move(s,
                DialogueState.AWAITING_REGISTRATION_NAME, Map.of(), Instant.now().plus(REGISTRATION_TIMEOUT),
                "Напиши имя игрока в течение 30 секунд. Отмена: /cancel"));
        register(table, DialogueState.AWAITING_REGISTRATION_NAME, DialogueEvent.Text.class, (s, e) -> {
            String name = ((DialogueEvent.Text) e).value().strip();
            if (name.isBlank()) return rejected(s, "Имя не может быть пустым. Напиши имя или /cancel.");
            Map<String, String> ctx = Map.of("intent", "register", "name", name);
            return move(s, DialogueState.REGISTERED, ctx, null, "Имя принято: " + name);
        });
        register(table, DialogueState.REGISTERED, DialogueEvent.Start.class, (s, e) ->
                rejected(s, "Ты уже зарегистрирован. Изменить имя можно командой /name."));
        register(table, DialogueState.REGISTERED, DialogueEvent.Callback.class, (s, e) -> {
            String action = ((DialogueEvent.Callback) e).action();
            if (!"rename".equals(action)) return rejected(s, hint(s.state()));
            return move(s, DialogueState.AWAITING_RENAME, Map.of("intent", "rename"), null,
                    "Напиши новое имя или /cancel.");
        });
        register(table, DialogueState.AWAITING_RENAME, DialogueEvent.Text.class, (s, e) -> {
            String name = ((DialogueEvent.Text) e).value().strip();
            if (name.isBlank()) return rejected(s, "Имя не может быть пустым. Напиши имя или /cancel.");
            Map<String, String> ctx = Map.of("intent", "rename", "name", name);
            return move(s, DialogueState.REGISTERED, ctx, null, "Новое имя принято: " + name);
        });
        for (DialogueState state : DialogueState.values()) {
            register(table, state, DialogueEvent.Help.class, (s, e) -> rejected(s, help(state)));
            register(table, state, DialogueEvent.Cancel.class, (s, e) -> cancel(s));
            register(table, state, DialogueEvent.Back.class, (s, e) -> cancel(s));
        }
        return Map.copyOf(table);
    }

    private static void register(Map<TransitionKey, DialogueTransition> table, DialogueState state,
                                 Class<? extends DialogueEvent> event, DialogueTransition transition) {
        table.put(new TransitionKey(state, event), transition);
    }

    private static DialogueOutcome move(DialogueSession s, DialogueState state, Map<String, String> context,
                                        Instant expiry, String message) {
        return new DialogueOutcome(new DialogueSession(s.userId(), state, context, s.revision() + 1, expiry), message, true);
    }
    private static DialogueOutcome rejected(DialogueSession s, String message) {
        return new DialogueOutcome(s, message, false);
    }
    private static DialogueOutcome cancel(DialogueSession s) {
        return new DialogueOutcome(new DialogueSession(s.userId(), DialogueState.IDLE, Map.of(), s.revision() + 1, null),
                "Действие отменено. Возврат в главное меню.", true);
    }
    private static String help(DialogueState state) {
        return switch (state) {
            case IDLE -> "Напиши /start, чтобы начать регистрацию.";
            case AWAITING_REGISTRATION_NAME -> "Ожидаю имя игрока. Отмена: /cancel.";
            case REGISTERED -> "Регистрация завершена. Команды: /menu, /cards, /name.";
            case AWAITING_RENAME -> "Ожидаю новое имя. Отмена: /cancel.";
        };
    }
    private static String hint(DialogueState state) {
        return switch (state) {
            case IDLE -> "Сначала начни с /start. Подсказка: /help.";
            case AWAITING_REGISTRATION_NAME -> "Сейчас нужно отправить имя или /cancel.";
            case REGISTERED -> "Используй /menu или /help.";
            case AWAITING_RENAME -> "Сейчас нужно отправить новое имя или /cancel.";
        };
    }
}
