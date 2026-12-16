package ru.himukai.multiversecards.domain.pve;

import java.util.Map;
import java.util.List;

public record BattleResult(BattleOutcome outcome, Map<String, Integer> remainingCardHp,
                           int remainingEnemyHp, int rounds, List<BattleRound> roundLog) {
    public BattleResult {
        if (outcome == null) throw new IllegalArgumentException("outcome обязателен");
        remainingCardHp = Map.copyOf(remainingCardHp);
        roundLog = List.copyOf(roundLog);
        if (remainingEnemyHp < 0 || rounds < 1) throw new IllegalArgumentException("Некорректный результат боя");
        if (roundLog.size() != rounds) throw new IllegalArgumentException("Лог должен содержать каждый завершённый раунд");
    }

    public BattleResult(BattleOutcome outcome, Map<String, Integer> remainingCardHp,
                        int remainingEnemyHp, int rounds) {
        this(outcome, remainingCardHp, remainingEnemyHp, rounds, java.util.Collections.nCopies(rounds,
                new BattleRound(1, true, remainingEnemyHp, false, false, 0,
                        false, false, remainingCardHp, Map.of())));
    }
}
