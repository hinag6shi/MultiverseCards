package ru.himukai.multiversecards.dialogue;

import java.time.Instant;
import java.util.Map;

public record DialogueSession(long userId, DialogueState state, Map<String, String> context,
                              long revision, Instant expiresAt) {
    public DialogueSession {
        context = Map.copyOf(context);
    }
}
