package ru.himukai.multiversecards.domain.pve;

import java.util.Map;

/** Observable result of one completed combat round, suitable for an animated battle log. */
public record BattleRound(int number, boolean squadFirst,
                          int enemyHp, boolean squadAttackPerformed, boolean squadAttackMissed, int squadDamage,
                          boolean enemyAttackPerformed, boolean enemyAttackMissed,
                          Map<String, Integer> remainingCardHp, Map<String, Integer> cardDamage) {
    public BattleRound {
        if (number < 1 || enemyHp < 0 || squadDamage < 0) throw new IllegalArgumentException("Некорректный раунд боя");
        remainingCardHp = Map.copyOf(remainingCardHp);
        cardDamage = Map.copyOf(cardDamage);
    }
}
