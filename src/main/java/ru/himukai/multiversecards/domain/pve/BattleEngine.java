package ru.himukai.multiversecards.domain.pve;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.random.RandomGenerator;

/** Pure combat simulation. Persist the returned snapshot only after the fight completes. */
public final class BattleEngine {
    public static final double MISS_CHANCE = 0.05;
    private static final int MAX_ROUNDS = 10_000;

    public BattleResult battle(List<BattleCard> squad, BattleEnemy enemy, RandomGenerator random) {
        if (squad == null || squad.isEmpty()) throw new IllegalArgumentException("Отряд не может быть пустым");
        if (enemy == null || random == null) throw new IllegalArgumentException("Враг и генератор случайных чисел обязательны");
        if (squad.stream().map(BattleCard::cardId).distinct().count() != squad.size()) {
            throw new IllegalArgumentException("ID карт в отряде должны быть уникальны");
        }

        Map<String, Integer> hp = new HashMap<>();
        squad.forEach(card -> hp.put(card.cardId(), card.hp()));
        int enemyHp = enemy.hp();
        boolean squadFirst = random.nextBoolean();
        int rounds = 0;

        while (enemyHp > 0 && hp.values().stream().anyMatch(value -> value > 0) && rounds < MAX_ROUNDS) {
            rounds++;
            if (squadFirst) {
                enemyHp = squadAttack(squad, hp, enemyHp, enemy.df(), random);
                if (enemyHp > 0) attackSquad(squad, hp, enemy.st(), random);
            } else {
                attackSquad(squad, hp, enemy.st(), random);
                if (hp.values().stream().anyMatch(value -> value > 0)) {
                    enemyHp = squadAttack(squad, hp, enemyHp, enemy.df(), random);
                }
            }
        }
        // A pathological RNG can miss forever; fail closed so simulations always terminate and grant no win.
        BattleOutcome outcome = enemyHp == 0 ? BattleOutcome.VICTORY : BattleOutcome.DEFEAT;
        return new BattleResult(outcome, hp, enemyHp, rounds);
    }

    private int squadAttack(List<BattleCard> squad, Map<String, Integer> hp, int enemyHp, int enemyDf,
                            RandomGenerator random) {
        if (misses(random)) return enemyHp;
        int totalSt = squad.stream().filter(card -> hp.get(card.cardId()) > 0).mapToInt(BattleCard::st).sum();
        return Math.max(0, enemyHp - Math.max(1, totalSt - enemyDf));
    }

    private void attackSquad(List<BattleCard> squad, Map<String, Integer> hp, int enemySt, RandomGenerator random) {
        if (misses(random)) return;
        for (BattleCard card : squad) {
            int currentHp = hp.get(card.cardId());
            if (currentHp > 0) {
                int damage = Math.max(1, enemySt - card.df());
                hp.put(card.cardId(), Math.max(0, currentHp - damage));
            }
        }
    }

    private boolean misses(RandomGenerator random) {
        return random.nextDouble() < MISS_CHANCE;
    }
}
