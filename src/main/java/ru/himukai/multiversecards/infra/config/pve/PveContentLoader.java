package ru.himukai.multiversecards.infra.config.pve;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** Loads and cross-validates configurable campaign and enemy JSON resources. */
public final class PveContentLoader {
    private PveContentLoader() { }

    public record Enemy(String id, String name, String rarity, String hiddenRarity,
                        int hp, int st, int df, String image) {
        /** Compatibility constructor for programmatic combat fixtures. */
        public Enemy(String id, String name, int hp, int st, int df, String image) {
            this(id, name, "ENEMY", null, hp, st, df, image);
        }
    }
    public record Drop(String cardId, double probability) { }
    public record Stage(String id, String enemyId, String type, String label,
                        int goldMin, int goldMax, List<String> guaranteedCards, List<Drop> drops) { }
    public record Campaign(String id, String universe, int squadSize, List<Stage> stages) { }
    public record Content(List<Campaign> campaigns, List<Enemy> enemies) { }

    public static Content load(InputStream campaignsJson, InputStream enemiesJson, Set<String> cardIds, ObjectMapper mapper) {
        try {
            JsonNode enemyRoot = mapper.readTree(enemiesJson);
            JsonNode campaignRoot = mapper.readTree(campaignsJson);
            List<Enemy> enemies = readEnemies(enemyRoot);
            List<Campaign> campaigns = readCampaigns(campaignRoot);
            validate(campaigns, enemies, cardIds);
            return new Content(List.copyOf(campaigns), List.copyOf(enemies));
        } catch (IOException | RuntimeException e) {
            throw new IllegalArgumentException("Некорректная конфигурация PvE", e);
        }
    }

    private static List<Enemy> readEnemies(JsonNode root) {
        JsonNode entries = root.path("enemies");
        require(entries.isArray(), "enemies должен быть массивом");
        List<Enemy> result = new ArrayList<>();
        for (JsonNode n : entries) {
            String rarity = text(n, "rarity");
            require(rarity.equals("ENEMY"), "редкость отображения врага должна быть ENEMY");
            JsonNode hidden = n.get("hiddenRarity");
            String hiddenRarity = hidden == null ? null : hidden.asText();
            if (hidden != null) require(hidden.isTextual() && Set.of("COMMON", "UNCOMMON", "RARE", "EPIC", "MYTHIC", "LEGENDARY", "DIVINE").contains(hiddenRarity),
                    "hiddenRarity должен быть допустимой скрытой редкостью");
            result.add(new Enemy(text(n, "id"), text(n, "name"), rarity, hiddenRarity,
                    positive(n, "hp"), nonNegative(n, "st"), nonNegative(n, "df"), text(n, "image")));
        }
        return result;
    }

    private static List<Campaign> readCampaigns(JsonNode root) {
        JsonNode entries = root.path("campaigns");
        require(entries.isArray(), "campaigns должен быть массивом");
        List<Campaign> result = new ArrayList<>();
        for (JsonNode c : entries) {
            JsonNode stagesNode = c.path("stages");
            require(stagesNode.isArray() && !stagesNode.isEmpty(), "stages должен быть непустым массивом");
            List<Stage> stages = new ArrayList<>();
            for (JsonNode s : stagesNode) {
                List<String> guaranteed = strings(s.path("guaranteedCards"));
                List<Drop> drops = new ArrayList<>();
                JsonNode dropNodes = s.path("drops");
                require(dropNodes.isArray(), "drops должен быть массивом");
                for (JsonNode d : dropNodes) {
                    String cardId = text(d, "cardId");
                    JsonNode p = d.get("probability");
                    require(p != null && p.isNumber() && p.doubleValue() >= 0 && p.doubleValue() <= 1,
                            "probability должен быть в диапазоне [0,1]");
                    drops.add(new Drop(cardId, p.doubleValue()));
                }
                stages.add(new Stage(text(s,"id"), text(s,"enemyId"), text(s,"type"), text(s,"label"),
                        nonNegative(s,"goldMin"), nonNegative(s,"goldMax"), guaranteed, List.copyOf(drops)));
            }
            result.add(new Campaign(text(c,"id"), text(c,"universe"), positive(c,"squadSize"), List.copyOf(stages)));
        }
        return result;
    }

    private static void validate(List<Campaign> campaigns, List<Enemy> enemies, Set<String> cardIds) {
        unique(enemies.stream().map(Enemy::id).toList(), "enemy ID");
        unique(campaigns.stream().map(Campaign::id).toList(), "campaign ID");
        Set<String> enemyIds = new HashSet<>(enemies.stream().map(Enemy::id).toList());
        Set<String> campaignStageIds = new HashSet<>();
        for (Campaign c : campaigns) {
            Set<String> stageIds = new HashSet<>();
            for (Stage s : c.stages()) {
                require(stageIds.add(s.id()), "повторяющийся stage ID " + s.id());
                require(campaignStageIds.add(c.id() + ":" + s.id()), "повторяющийся stage ID");
                require(enemyIds.contains(s.enemyId()), "неизвестный enemy ID " + s.enemyId());
                require(Set.of("NORMAL", "ELITE", "BOSS").contains(s.type()), "неизвестный тип этапа " + s.type());
                require(s.goldMin() <= s.goldMax(), "goldMin больше goldMax");
                require(s.type().equals("BOSS") || s.guaranteedCards().isEmpty(), "гарантированные карты допустимы только у босса");
                require(!s.type().equals("BOSS") || !s.guaranteedCards().isEmpty(), "у босса должен быть guaranteedCards");
                for (String id : s.guaranteedCards()) require(cardIds.contains(id), "неизвестный card ID " + id);
                double sum = s.drops().stream().mapToDouble(Drop::probability).sum();
                require(sum <= 1.0 + 1e-12, "сумма вероятностей drops больше 1");
                unique(s.drops().stream().map(Drop::cardId).toList(), "повторяющийся card ID в drops");
                for (Drop drop : s.drops()) require(cardIds.contains(drop.cardId()), "неизвестный card ID " + drop.cardId());
            }
        }
    }

    private static List<String> strings(JsonNode n) {
        require(n.isArray(), "guaranteedCards должен быть массивом");
        List<String> result = new ArrayList<>();
        for (JsonNode x : n) { require(x.isTextual() && !x.asText().isBlank(), "card ID должен быть строкой"); result.add(x.asText()); }
        return List.copyOf(result);
    }
    private static String text(JsonNode n, String key) { JsonNode v=n.get(key); require(v!=null&&v.isTextual()&&!v.asText().isBlank(), key+" должен быть непустой строкой"); return v.asText(); }
    private static int positive(JsonNode n,String key) { int v=nonNegative(n,key); require(v>0,key+" должен быть > 0"); return v; }
    private static int nonNegative(JsonNode n,String key) { JsonNode v=n.get(key); require(v!=null&&v.isIntegralNumber()&&v.canConvertToInt()&&v.intValue()>=0,key+" должен быть целым числом >= 0"); return v.intValue(); }
    private static void unique(List<String> values,String message) { require(new HashSet<>(values).size()==values.size(),message); }
    private static void require(boolean valid,String message) { if(!valid) throw new IllegalArgumentException(message); }
}
