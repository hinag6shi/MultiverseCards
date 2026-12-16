package ru.himukai.multiversecards.service.pve;

import ru.himukai.multiversecards.domain.card.TemplateId;
import ru.himukai.multiversecards.domain.card.UpgradeRules;
import ru.himukai.multiversecards.domain.player.Player;
import ru.himukai.multiversecards.domain.player.PlayerId;
import ru.himukai.multiversecards.domain.pve.*;
import ru.himukai.multiversecards.infra.config.pve.PveContentLoader;
import ru.himukai.multiversecards.infra.db.pve.PveCampaignRepository;
import ru.himukai.multiversecards.service.PlayerService;

import java.time.Duration;
import java.time.Instant;
import java.util.*;
import java.util.random.RandomGenerator;

/** Synchronous orchestration; no in-flight round is persisted. */
public final class PveService {
    private static final Duration REPEAT_COOLDOWN = Duration.ofHours(2);
    private final PveContentLoader.Content content;
    private final PveCampaignRepository campaigns;
    private final PlayerService players;
    private final UpgradeRules upgrades;
    private final BattleEngine battleEngine;
    private final RandomGenerator random;
    private final StageAccessPolicy access = new StageAccessPolicy();

    public PveService(PveContentLoader.Content content, PveCampaignRepository campaigns,
                      PlayerService players, UpgradeRules upgrades, BattleEngine battleEngine,
                      RandomGenerator random) {
        this.content = Objects.requireNonNull(content);
        this.campaigns = Objects.requireNonNull(campaigns);
        this.players = Objects.requireNonNull(players);
        this.upgrades = Objects.requireNonNull(upgrades);
        this.battleEngine = Objects.requireNonNull(battleEngine);
        this.random = Objects.requireNonNull(random);
    }

    public BattleResult play(long playerId, String campaignId, String stageId,
                             List<String> selectedCardIds, Instant now) {
        PveContentLoader.Campaign campaign = content.campaigns().stream()
                .filter(c -> c.id().equals(campaignId)).findFirst()
                .orElseThrow(() -> new IllegalArgumentException("Неизвестная кампания"));
        PveContentLoader.Stage stage = campaign.stages().stream().filter(s -> s.id().equals(stageId)).findFirst()
                .orElseThrow(() -> new IllegalArgumentException("Неизвестный этап"));
        var progress = campaigns.load(playerId, campaignId);
        var denial = access.check(campaign.stages(), progress, stageId, now);
        if (denial != StageAccessPolicy.Denial.NONE) throw new StageUnavailableException(denial);
        if (selectedCardIds.size() != campaign.squadSize()
                || new HashSet<>(selectedCardIds).size() != campaign.squadSize()) {
            throw new IllegalArgumentException("Выбери ровно " + campaign.squadSize() + " разных карт");
        }
        Player player = players.find(new PlayerId(playerId)).orElseThrow(() -> new IllegalArgumentException("Игрок не найден"));
        Map<String, PveCampaignRepository.CardHp> hpState = progress == null ? new HashMap<>() : new HashMap<>(progress.cardHp());
        List<BattleCard> squad = new ArrayList<>();
        Map<String, PveCampaignRepository.CardHp> selectedHp = new HashMap<>();
        for (String id : selectedCardIds) {
            var owned = player.cards().find(new TemplateId(id)).orElseThrow(() -> new IllegalArgumentException("Карта не принадлежит игроку: " + id));
            var stats = upgrades.upgraded(owned.template().baseStats(), owned.boosts());
            var saved = hpState.get(id);
            int currentHp = saved == null ? stats.hp() : Math.min(saved.hp(), stats.hp());
            squad.add(new BattleCard(id, currentHp, stats.st(), stats.df()));
            selectedHp.put(id, new PveCampaignRepository.CardHp(currentHp, stats.hp()));
        }
        campaigns.saveFormation(playerId, campaignId, stageId, selectedCardIds, selectedHp);
        var enemy = content.enemies().stream().filter(e -> e.id().equals(stage.enemyId())).findFirst()
                .orElseThrow(() -> new IllegalStateException("Враг этапа отсутствует"));
        BattleResult result = battleEngine.battle(squad,
                new BattleEnemy(enemy.id(), enemy.hp(), enemy.st(), enemy.df()), random);
        if (result.outcome() == BattleOutcome.DEFEAT) {
            String previous = previousStage(campaign.stages(), stageId);
            campaigns.recordDefeat(playerId, campaignId, stageId, previous, now);
            return result;
        }
        Map<String, PveCampaignRepository.CardHp> remaining = new HashMap<>();
        for (BattleCard card : squad) remaining.put(card.cardId(), new PveCampaignRepository.CardHp(
                result.remainingCardHp().get(card.cardId()), selectedHp.get(card.cardId()).maxHp()));
        campaigns.saveFormation(playerId, campaignId, stageId, selectedCardIds, remaining);
        int wins = progress == null || progress.stages().get(stageId) == null ? 0 : progress.stages().get(stageId).victories();
        Instant cooldown = wins >= 4 ? now.plus(REPEAT_COOLDOWN) : null;
        long gold = random.nextLong((long) stage.goldMin(), (long) stage.goldMax() + 1);
        List<String> rewards = drawCards(stage);
        Set<String> alreadyOwned = new HashSet<>();
        player.cards().all().forEach(card -> alreadyOwned.add(card.templateId().value()));
        List<PveCampaignRepository.CardReward> cardRewards = rewards.stream().map(id -> {
            boolean duplicate = !alreadyOwned.add(id);
            return new PveCampaignRepository.CardReward(id, duplicate ? upgrades.shardsPerDuplicate() : 0);
        }).toList();
        String nextStageId = nextStage(campaign.stages(), stageId);
        if (!campaigns.recordVictory(playerId, campaignId, stageId, nextStageId, UUID.randomUUID(), gold, cardRewards, now, cooldown)) {
            throw new IllegalStateException("Награда за этот бой уже была выдана");
        }
        return result;
    }

    private List<String> drawCards(PveContentLoader.Stage stage) {
        List<String> result = new ArrayList<>(1);
        if (stage.type().equals("BOSS")) result.add(stage.guaranteedCards().get(random.nextInt(stage.guaranteedCards().size())));
        double roll = random.nextDouble();
        double cumulative = 0;
        for (var drop : stage.drops()) {
            cumulative += drop.probability();
            if (roll < cumulative) { result.add(drop.cardId()); break; }
        }
        return List.copyOf(result);
    }

    private static String previousStage(List<PveContentLoader.Stage> stages, String stageId) {
        for (int i = 1; i < stages.size(); i++) if (stages.get(i).id().equals(stageId)) return stages.get(i - 1).id();
        return null;
    }

    private static String nextStage(List<PveContentLoader.Stage> stages, String stageId) {
        for (int i = 0; i + 1 < stages.size(); i++) if (stages.get(i).id().equals(stageId)) return stages.get(i + 1).id();
        return null;
    }

    public static final class StageUnavailableException extends IllegalStateException {
        private final StageAccessPolicy.Denial denial;
        public StageUnavailableException(StageAccessPolicy.Denial denial) { super("Этап недоступен: " + denial); this.denial = denial; }
        public StageAccessPolicy.Denial denial() { return denial; }
    }
}
