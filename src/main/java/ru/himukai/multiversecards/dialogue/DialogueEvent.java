package ru.himukai.multiversecards.dialogue;

public sealed interface DialogueEvent permits DialogueEvent.Start, DialogueEvent.Text,
        DialogueEvent.Cancel, DialogueEvent.Back, DialogueEvent.Help, DialogueEvent.Callback {
    record Start() implements DialogueEvent {}
    record Text(String value) implements DialogueEvent {}
    record Cancel() implements DialogueEvent {}
    record Back() implements DialogueEvent {}
    record Help() implements DialogueEvent {}
    record Callback(long revision, String action) implements DialogueEvent {}
}
