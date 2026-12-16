package ru.himukai.multiversecards.service.pve;

import org.junit.jupiter.api.Test;
import ru.himukai.multiversecards.domain.card.*;
import ru.himukai.multiversecards.domain.player.*;
import ru.himukai.multiversecards.domain.pve.BattleEngine;
import ru.himukai.multiversecards.domain.pve.BattleOutcome;
import ru.himukai.multiversecards.infra.config.pve.PveContentLoader;
import ru.himukai.multiversecards.infra.db.pve.PveCampaignRepository;
import ru.himukai.multiversecards.service.PlayerService;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

class PveServiceTest {
    private static final Instant NOW = Instant.parse("2026-12-16T18:00:00Z");

    @Test void requiresExactOwnedFormationBeforeStartingBattle() {
        Fixture f = new Fixture(true);
        assertThrows(IllegalArgumentException.class, () -> f.service.play(7, "c", "s", List.of(), NOW));
        assertFalse(f.repo.formationSaved);
        assertThrows(IllegalArgumentException.class, () -> f.service.play(7, "c", "s", List.of("missing"), NOW));
        assertFalse(f.repo.formationSaved);
    }

    @Test void victoryPersistsRemainingHpAndGrantsRewardsOnce() {
        Fixture f = new Fixture(true);
        var result = f.service.play(7, "c", "s", List.of("card"), NOW);
        assertEquals(BattleOutcome.VICTORY, result.outcome());
        assertEquals(10, f.repo.savedHp.get("card").hp());
        assertEquals(1, f.repo.victories);
        assertEquals(7, f.repo.gold);
        assertEquals(List.of("reward"), f.repo.cards);
        assertNull(f.repo.cooldown);
    }

    @Test void defeatRestoresAndLocksWithoutRewardOrVictory() {
        Fixture f = new Fixture(false);
        var result = f.service.play(7, "c", "s", List.of("card"), NOW);
        assertEquals(BattleOutcome.DEFEAT, result.outcome());
        assertEquals(1, f.repo.defeats);
        assertEquals(0, f.repo.victories);
        assertEquals(0, f.repo.gold);
        assertEquals(10, f.repo.savedHp.get("card").hp());
    }

    @Test void fifthVictoryStartsTwoHourCooldown() {
        Fixture f = new Fixture(true);
        f.repo.state = new PveCampaignRepository.CampaignState("s", List.of("card"), Map.of(),
                Map.of("s", new PveCampaignRepository.StageState(4, null, false)));
        f.service.play(7, "c", "s", List.of("card"), NOW);
        assertEquals(NOW.plusSeconds(7200), f.repo.cooldown);
    }

    @Test void duplicateWithinBossGuaranteedAndChanceRewardsBecomesShards() {
        Fixture f = new Fixture(true, true);
        f.service.play(7, "c", "s", List.of("card"), NOW);
        assertEquals(2, f.repo.rewardEntries.size());
        assertEquals(0, f.repo.rewardEntries.getFirst().duplicateShards());
        assertEquals(1, f.repo.rewardEntries.getLast().duplicateShards());
    }

    private static final class Fixture {
        final Repo repo = new Repo();
        final PveService service;
        Fixture(boolean win) {
            this(win, false);
        }
        Fixture(boolean win, boolean boss) {
            var template = new CardTemplate(new TemplateId("card"), "Card", "Universe", Rarity.COMMON,
                    new Stats(10, win ? 100 : 0, 0), false);
            var player = new Player(new PlayerId(7), "Player", 0,
                    new CardCollection(List.of(OwnedCard.fresh(template, NOW))));
            PlayerService players = new PlayerService() {
                public Player start(PlayerId id, String name) { return player; }
                public Optional<Player> find(PlayerId id) { return Optional.of(player); }
                public Optional<Player> rename(PlayerId id, String name) { return Optional.of(player); }
            };
            var campaign = new PveContentLoader.Campaign("c", "Universe", 1,
                    List.of(new PveContentLoader.Stage("s", "e", boss ? "BOSS" : "NORMAL", "Stage", 7, 7,
                            boss ? List.of("reward") : List.of(), List.of(new PveContentLoader.Drop("reward", 1)))));
            var content = new PveContentLoader.Content(List.of(campaign), List.of(
                    new PveContentLoader.Enemy("e", "Enemy", win ? 5 : 10, win ? 0 : 100, 0, "enemy.png")));
            var balance = new UpgradeBalance(21, new UpgradeBalance.StatPercentages(BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO),
                    new UpgradeBalance.GoldCost(0,0,0), Arrays.stream(Rarity.values()).collect(java.util.stream.Collectors.toMap(r -> r, r -> 0)), 1);
            service = new PveService(content, repo, players, new UpgradeRules(balance), new BattleEngine(), new FixedRandom(win));
        }
    }

    private static final class FixedRandom extends Random {
        private final boolean squadStarts;
        FixedRandom(boolean squadStarts) { this.squadStarts = squadStarts; }
        @Override public boolean nextBoolean() { return squadStarts; }
        @Override public double nextDouble() { return 0.5; }
        @Override public long nextLong(long bound) { return 0; }
        @Override public int nextInt(int bound) { return 0; }
    }

    private static final class Repo implements PveCampaignRepository {
        CampaignState state;
        Map<String, CardHp> savedHp = Map.of();
        boolean formationSaved;
        int victories, defeats;
        long gold;
        List<String> cards = List.of();
        List<CardReward> rewardEntries = List.of();
        Instant cooldown;
        public CampaignState load(long playerId, String campaignId) { return state; }
        public void saveFormation(long playerId, String campaignId, String currentStageId, List<String> ids, Map<String, CardHp> hp) {
            formationSaved = true; savedHp = Map.copyOf(hp);
        }
        public boolean recordVictory(long p, String c, String s, String next, UUID key, long amount, List<CardReward> rewards, Instant now, Instant until) {
            victories++; gold += amount; rewardEntries = List.copyOf(rewards);
            cards = rewards.stream().map(CardReward::cardId).toList(); cooldown = until; return true;
        }
        public void recordDefeat(long p, String c, String s, String previous, Instant now) {
            defeats++;
            savedHp = Map.of("card", new CardHp(10, 10));
        }
    }
}
