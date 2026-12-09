package ru.himukai.multiversecards.service;

@FunctionalInterface
public interface SlotMachine {
    int spin(long chatId);
}
