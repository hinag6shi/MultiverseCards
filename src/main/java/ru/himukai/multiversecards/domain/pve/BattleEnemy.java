package ru.himukai.multiversecards.domain.pve;

/** Combat snapshot; stats are supplied as-is and are never rarity-scaled here. */
public record BattleEnemy(String enemyId, int hp, int st, int df) {
    public BattleEnemy {
        if (enemyId == null || enemyId.isBlank()) throw new IllegalArgumentException("enemyId обязателен");
        if (hp <= 0 || st < 0 || df < 0) throw new IllegalArgumentException("Некорректные характеристики врага");
    }
}
