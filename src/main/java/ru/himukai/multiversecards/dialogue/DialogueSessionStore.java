package ru.himukai.multiversecards.dialogue;

import java.util.Optional;

public interface DialogueSessionStore {
    Optional<DialogueSession> find(long userId);
    void save(DialogueSession session);
}
