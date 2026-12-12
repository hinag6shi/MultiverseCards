package ru.himukai.multiversecards.dialogue;

@FunctionalInterface
interface DialogueTransition {
    DialogueOutcome apply(DialogueSession current, DialogueEvent event);
}
