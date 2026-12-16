package ru.himukai.multiversecards.dialogue;

public record DialogueOutcome(DialogueSession session, String message, boolean accepted) {}
