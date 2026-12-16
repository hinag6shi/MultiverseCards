package ru.himukai.multiversecards.infra.db.pve;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public interface PveCampaignRepository {
    CampaignState load(long playerId, String campaignId);
    void saveFormation(long playerId, String campaignId, String currentStageId,
                       List<String> cardIds, Map<String, CardHp> cardHp);
    boolean recordVictory(long playerId, String campaignId, String stageId, String nextStageId, UUID rewardKey,
                          long gold, List<CardReward> cards, Instant now, Instant cooldownUntil);
    void recordDefeat(long playerId, String campaignId, String stageId,
                      String precedingStageId, Instant now);

    record CardHp(int hp, int maxHp) {
        public CardHp {
            if (hp < 0 || maxHp < 0 || hp > maxHp) throw new IllegalArgumentException("Invalid campaign HP");
        }
    }
    record CardReward(String cardId, int duplicateShards) {
        public CardReward {
            if (duplicateShards < 0) throw new IllegalArgumentException("Negative shard reward");
        }
    }
    record StageState(int victories, Instant cooldownUntil, boolean lockedAfterLoss) {}
    record CampaignState(String currentStageId, List<String> formation,
                         Map<String, CardHp> cardHp, Map<String, StageState> stages) {
        public CampaignState {
            formation = List.copyOf(formation);
            cardHp = Map.copyOf(cardHp);
            stages = Map.copyOf(stages);
        }
    }
}
