package ru.himukai.multiversecards.commands.pve;

import org.junit.jupiter.api.Test;
import ru.himukai.multiversecards.core.CommandContext;
import ru.himukai.multiversecards.domain.card.*;
import ru.himukai.multiversecards.domain.player.*;
import ru.himukai.multiversecards.domain.pve.BattleEngine;
import ru.himukai.multiversecards.infra.config.pve.PveContentLoader;
import ru.himukai.multiversecards.infra.config.CardJsonLoader;
import ru.himukai.multiversecards.infra.db.pve.PveCampaignRepository;
import ru.himukai.multiversecards.service.PlayerService;
import ru.himukai.multiversecards.service.pve.PveService;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.*;
import com.fasterxml.jackson.databind.ObjectMapper;

import static org.junit.jupiter.api.Assertions.*;

class PveCommandTest {
    @Test void productionCampaignResourcesLoadWithCurrentCardCatalog() throws Exception {
        var mapper = new ObjectMapper();
        try (var campaigns = getClass().getClassLoader().getResourceAsStream("pve/campaigns/sanrio.json");
             var enemies = getClass().getClassLoader().getResourceAsStream("pve/enemies/enemies.json")) {
            var cards = CardJsonLoader.load(mapper).stream().map(c -> c.id().value()).collect(java.util.stream.Collectors.toSet());
            var content = PveContentLoader.load(campaigns, enemies, cards, mapper);
            assertEquals(5, content.campaigns().getFirst().stages().size());
            var boss = content.enemies().stream().filter(e -> e.id().equals("sanrio_kuromi_monster")).findFirst().orElseThrow();
            assertEquals("ENEMY", boss.rarity());
            assertEquals("DIVINE", boss.hiddenRarity());
        }
    }

    @Test void stageTilesShowEnemySeparatelyAndPaginate() {
        Fixture f = new Fixture();
        f.repo.state = new PveCampaignRepository.CampaignState(null, List.of(), Map.of(), Map.of(
                "s1", new PveCampaignRepository.StageState(1, null, false)));
        var response = f.command.execute(new CommandContext("tg:44", List.of("campaign", "c", "0")));
        assertEquals(12, response.keyboard().rows().size()); // ten tiles, arrow row, back row
        assertTrue(response.keyboard().rows().getFirst().getFirst().label().startsWith("✅"));
        assertTrue(response.keyboard().rows().get(1).getFirst().label().startsWith("🔓"));
        assertTrue(response.keyboard().rows().getFirst().getFirst().label().contains("ENEMY: Monster"));
        assertEquals("/pve campaign c 1", response.keyboard().rows().get(10).getLast().commandText());
    }

    @Test void victoryOffersDirectNavigationToNextStage() {
        Fixture f = new Fixture();
        f.command.execute(new CommandContext("tg:44", List.of("pick", "c", "s1", "a")));
        f.command.execute(new CommandContext("tg:44", List.of("pick", "c", "s1", "b")));

        var result = f.command.execute(new CommandContext("tg:44", List.of("fight", "c", "s1")));

        assertTrue(result.text().contains("🏆 Победа"));
        assertEquals("/pve prepare c s2", result.keyboard().rows().getFirst().getFirst().commandText());
        assertEquals(1_400, result.animationDelayMillis());
        assertEquals(1_800, result.animationResultDelayMillis());
        assertTrue(result.animationFrames().getFirst().contains("HP 1 · ST 0 · DF 0"));
        assertEquals(1_400, result.animationDelayMillis());
        assertEquals(1_800, result.animationResultDelayMillis());
        assertTrue(result.animationFrames().getFirst().contains("HP 10/10 · ST 10 · DF 0"));
        assertTrue(result.animationFrames().getLast().contains("Раунд 1"));
        assertTrue(result.animationFrames().getLast().contains("HP: 0/1"));
        var stages = f.command.execute(new CommandContext("tg:44", List.of("campaign", "c", "0")));
        assertTrue(stages.keyboard().rows().getFirst().getFirst().label().startsWith("✅"));
        assertTrue(stages.keyboard().rows().get(1).getFirst().label().startsWith("🔓"));
    }

    @Test void onlyExactNumberOfOwnedCardsCanStart() {
        Fixture f = new Fixture();
        f.command.execute(new CommandContext("tg:44", List.of("pick", "c", "s1", "a")));
        var response = f.command.execute(new CommandContext("tg:44", List.of("fight", "c", "s1")));
        assertTrue(response.text().contains("ровно 2"));
        assertEquals(0, f.repo.victories);
    }

    private static final class Fixture {
        final Repo repo = new Repo();
        final Player player;
        final PveCommand command;
        Fixture() {
            player = new Player(new PlayerId(44), "Test", 0, new CardCollection(List.of(owned("a"), owned("b"))));
            PlayerService players = new PlayerService() {
                public Player start(PlayerId id, String name) { return player; }
                public Optional<Player> find(PlayerId id) { return Optional.of(player); }
                public Optional<Player> rename(PlayerId id, String name) { return Optional.of(player); }
            };
            List<PveContentLoader.Stage> stages = new ArrayList<>();
            for (int i = 1; i <= 12; i++) stages.add(new PveContentLoader.Stage("s" + i, "e", "NORMAL", "Stage", 0, 0, List.of(), List.of()));
            var content = new PveContentLoader.Content(List.of(new PveContentLoader.Campaign("c", "World", 2, stages)),
                    List.of(new PveContentLoader.Enemy("e", "Monster", 1, 0, 0, "enemy.png")));
            var zero = BigDecimal.ZERO;
            var balance = new UpgradeBalance(21, new UpgradeBalance.StatPercentages(zero, zero, zero),
                    new UpgradeBalance.GoldCost(0, 0, 0), Arrays.stream(Rarity.values()).collect(java.util.stream.Collectors.toMap(r -> r, r -> 0)), 1);
            var service = new PveService(content, repo, players, new UpgradeRules(balance), new BattleEngine(), new Random(2));
            command = new PveCommand(content, repo, players, service, new UpgradeRules(balance),
                    Clock.fixed(Instant.EPOCH, ZoneOffset.UTC));
        }
        private static OwnedCard owned(String id) { return OwnedCard.fresh(new CardTemplate(new TemplateId(id), id, "World", Rarity.COMMON, new Stats(10, 10, 0), false), Instant.EPOCH); }
    }

    private static final class Repo implements PveCampaignRepository {
        CampaignState state;
        int victories;
        public CampaignState load(long playerId, String campaignId) { return state; }
        public void saveFormation(long playerId, String campaignId, String currentStageId, List<String> cards, Map<String, CardHp> hp) {
            state = new CampaignState(currentStageId, cards, hp, Map.of());
        }
        public boolean recordVictory(long playerId, String campaignId, String stageId, String nextStageId, UUID rewardKey, long gold, List<CardReward> cards, Instant now, Instant cooldownUntil) {
            victories++;
            var stages = new HashMap<>(state == null ? Map.<String, StageState>of() : state.stages());
            var previous = stages.get(stageId);
            stages.put(stageId, new StageState(previous == null ? 1 : previous.victories() + 1,
                    cooldownUntil, false));
            state = new CampaignState(stageId, state == null ? List.of() : state.formation(),
                    state == null ? Map.of() : state.cardHp(), stages);
            return true;
        }
        public void recordDefeat(long playerId, String campaignId, String stageId, String precedingStageId, Instant now) { }
    }
}
