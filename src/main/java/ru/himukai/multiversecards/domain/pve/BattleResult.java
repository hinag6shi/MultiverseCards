package ru.himukai.multiversecards.domain.pve;

import java.util.Map;

public record BattleResult(BattleOutcome outcome, Map<String, Integer> remainingCardHp,
                           int remainingEnemyHp, int rounds) {
    public BattleResult {
        if (outcome == null) throw new IllegalArgumentException("outcome обязателен");
        remainingCardHp = Map.copyOf(remainingCardHp);
        if (remainingEnemyHp < 0 || rounds < 1) throw new IllegalArgumentException("Некорректный результат боя");
    }
}
