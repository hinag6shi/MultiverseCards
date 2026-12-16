package ru.himukai.multiversecards.domain.pve;

import java.util.HashMap;
import java.util.ArrayList;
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
        List<BattleRound> roundLog = new ArrayList<>();

        while (enemyHp > 0 && hp.values().stream().anyMatch(value -> value > 0) && rounds < MAX_ROUNDS) {
            rounds++;
            Attempt squadAttack = Attempt.skipped();
            Attempt enemyAttack = Attempt.skipped();
            if (squadFirst) {
                squadAttack = squadAttack(squad, hp, enemyHp, enemy.df(), random);
                enemyHp -= squadAttack.damage();
                if (enemyHp > 0) enemyAttack = attackSquad(squad, hp, enemy.st(), random);
            } else {
                enemyAttack = attackSquad(squad, hp, enemy.st(), random);
                if (hp.values().stream().anyMatch(value -> value > 0)) {
                    squadAttack = squadAttack(squad, hp, enemyHp, enemy.df(), random);
                    enemyHp -= squadAttack.damage();
                }
            }
            roundLog.add(new BattleRound(rounds, squadFirst, enemyHp,
                    squadAttack.performed(), squadAttack.missed(), squadAttack.damage(),
                    enemyAttack.performed(), enemyAttack.missed(), hp, enemyAttack.cardDamage()));
        }
        // A pathological RNG can miss forever; fail closed so simulations always terminate and grant no win.
        BattleOutcome outcome = enemyHp == 0 ? BattleOutcome.VICTORY : BattleOutcome.DEFEAT;
        return new BattleResult(outcome, hp, enemyHp, rounds, roundLog);
    }

    private Attempt squadAttack(List<BattleCard> squad, Map<String, Integer> hp, int enemyHp, int enemyDf,
                                RandomGenerator random) {
        if (misses(random)) return new Attempt(true, true, 0, Map.of());
        int totalSt = squad.stream().filter(card -> hp.get(card.cardId()) > 0).mapToInt(BattleCard::st).sum();
        int damage = Math.min(enemyHp, Math.max(1, totalSt - enemyDf));
        return new Attempt(true, false, damage, Map.of());
    }

    private Attempt attackSquad(List<BattleCard> squad, Map<String, Integer> hp, int enemySt, RandomGenerator random) {
        if (misses(random)) return new Attempt(true, true, 0, Map.of());
        Map<String, Integer> damageByCard = new HashMap<>();
        for (BattleCard card : squad) {
            int currentHp = hp.get(card.cardId());
            if (currentHp > 0) {
                int damage = Math.max(1, enemySt - card.df());
                int appliedDamage = Math.min(currentHp, damage);
                hp.put(card.cardId(), currentHp - appliedDamage);
                damageByCard.put(card.cardId(), appliedDamage);
            }
        }
        return new Attempt(true, false, damageByCard.values().stream().mapToInt(Integer::intValue).sum(), damageByCard);
    }

    private boolean misses(RandomGenerator random) {
        return random.nextDouble() < MISS_CHANCE;
    }

    private record Attempt(boolean performed, boolean missed, int damage, Map<String, Integer> cardDamage) {
        private Attempt {
            cardDamage = Map.copyOf(cardDamage);
        }
        private static Attempt skipped() { return new Attempt(false, false, 0, Map.of()); }
    }
}
