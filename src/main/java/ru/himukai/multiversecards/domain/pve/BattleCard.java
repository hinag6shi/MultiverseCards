package ru.himukai.multiversecards.domain.pve;

/** Combat snapshot; stats already include card upgrades and rarity scaling. */
public record BattleCard(String cardId, int hp, int st, int df) {
    public BattleCard {
        if (cardId == null || cardId.isBlank()) throw new IllegalArgumentException("cardId обязателен");
        if (hp < 0 || st < 0 || df < 0) throw new IllegalArgumentException("Характеристики не могут быть отрицательными");
    }
}
