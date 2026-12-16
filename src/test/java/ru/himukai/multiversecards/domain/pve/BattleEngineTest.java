package ru.himukai.multiversecards.domain.pve;

import org.junit.jupiter.api.Test;

import java.util.ArrayDeque;
import java.util.List;
import java.util.Queue;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.*;

class BattleEngineTest {
    private final BattleEngine engine = new BattleEngine();

    @Test
    void squadFirstUsesCombinedLiveAttackAndEnemyCannotReplyAfterDefeat() {
        BattleResult result = engine.battle(
                List.of(new BattleCard("a", 10, 7, 0), new BattleCard("b", 0, 100, 0)),
                new BattleEnemy("enemy", 4, 50, 3), rng(true, 0.9));

        assertEquals(BattleOutcome.VICTORY, result.outcome());
        assertEquals(0, result.remainingEnemyHp());
        assertEquals(1, result.rounds());
        assertEquals(10, result.remainingCardHp().get("a"));
        assertEquals(0, result.remainingCardHp().get("b"));
        var round = result.roundLog().getFirst();
        assertTrue(round.squadFirst());
        assertEquals(4, round.squadDamage());
        assertFalse(round.enemyAttackPerformed());
        assertEquals(0, round.enemyHp());
    }

    @Test
    void enemyAttackDamagesEachLivingCardSeparatelyAndDeadCardsDoNotAttack() {
        BattleResult result = engine.battle(
                List.of(new BattleCard("fragile", 3, 100, 2), new BattleCard("survivor", 8, 10, 2)),
                new BattleEnemy("enemy", 7, 5, 0), rng(false, 0.9, 0.9));

        assertEquals(BattleOutcome.VICTORY, result.outcome());
        assertEquals(0, result.remainingCardHp().get("fragile"));
        assertEquals(5, result.remainingCardHp().get("survivor"));
        assertEquals(0, result.remainingEnemyHp());
        var round = result.roundLog().getFirst();
        assertFalse(round.squadFirst());
        assertTrue(round.enemyAttackPerformed());
        assertEquals(3, round.cardDamage().get("fragile"));
        assertEquals(3, round.cardDamage().get("survivor"));
        assertEquals(0, round.remainingCardHp().get("fragile"));
        assertEquals(5, round.remainingCardHp().get("survivor"));
    }

    @Test
    void missCancelsWholeGroupAttack() {
        BattleResult result = engine.battle(
                List.of(new BattleCard("a", 10, 3, 1), new BattleCard("b", 10, 3, 1)),
                new BattleEnemy("enemy", 6, 0, 0), rng(true, 0.01, 0.9, 0.9));

        assertEquals(BattleOutcome.VICTORY, result.outcome());
        assertEquals(2, result.rounds());
        assertEquals(0, result.remainingEnemyHp());
    }

    @Test
    void squadCanLoseAndHpIsClampedAtZero() {
        BattleResult result = engine.battle(
                List.of(new BattleCard("a", 2, 1, 0)),
                new BattleEnemy("enemy", 100, 3, 0), rng(false, 0.9));

        assertEquals(BattleOutcome.DEFEAT, result.outcome());
        assertEquals(0, result.remainingCardHp().get("a"));
    }

    @Test
    void pathologicalRandomSourceStillTerminatesWithoutRewardableVictory() {
        Random missesForever = new Random() {
            @Override public boolean nextBoolean() { return true; }
            @Override public double nextDouble() { return 0.0; }
        };
        BattleResult result = engine.battle(List.of(new BattleCard("a", 10, 1, 0)),
                new BattleEnemy("enemy", 10, 0, 0), missesForever);
        assertEquals(BattleOutcome.DEFEAT, result.outcome());
        assertEquals(10_000, result.rounds());
        assertEquals(10, result.remainingEnemyHp());
    }

    @Test
    void rejectsEmptySquadAndDuplicateCardIds() {
        assertThrows(IllegalArgumentException.class, () -> engine.battle(List.of(),
                new BattleEnemy("enemy", 1, 1, 1), rng(true)));
        assertThrows(IllegalArgumentException.class, () -> engine.battle(
                List.of(new BattleCard("same", 1, 1, 1), new BattleCard("same", 1, 1, 1)),
                new BattleEnemy("enemy", 1, 1, 1), rng(true)));
    }

    private Random rng(boolean initiative, double... values) {
        Queue<Double> draws = new ArrayDeque<>();
        for (double value : values) draws.add(value);
        return new Random() {
            @Override public boolean nextBoolean() { return initiative; }
            @Override public double nextDouble() { return draws.isEmpty() ? 0.9 : draws.remove(); }
        };
    }
}
