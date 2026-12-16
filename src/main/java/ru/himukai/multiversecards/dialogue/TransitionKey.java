package ru.himukai.multiversecards.dialogue;

record TransitionKey(DialogueState state, Class<? extends DialogueEvent> eventType) {}
