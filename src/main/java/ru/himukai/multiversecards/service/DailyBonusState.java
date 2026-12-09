package ru.himukai.multiversecards.service;

import java.time.Instant;
import java.util.Objects;

public record DailyBonusState(boolean available, Instant availableAt) {
    public DailyBonusState {
        Objects.requireNonNull(availableAt, "availableAt");
    }
}
