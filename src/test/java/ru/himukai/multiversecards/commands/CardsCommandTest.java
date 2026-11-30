package ru.himukai.multiversecards.commands;

import org.junit.jupiter.api.Test;
import ru.himukai.multiversecards.core.CommandContext;
import ru.himukai.multiversecards.domain.card.Boosts;
import ru.himukai.multiversecards.domain.card.CardTemplate;
import ru.himukai.multiversecards.domain.card.Rarity;
import ru.himukai.multiversecards.domain.card.Stats;
import ru.himukai.multiversecards.domain.card.TemplateId;
import ru.himukai.multiversecards.domain.card.UpgradeBalance;
import ru.himukai.multiversecards.domain.card.UpgradeRules;
import ru.himukai.multiversecards.domain.player.CardCollection;
import ru.himukai.multiversecards.domain.player.OwnedCard;
import ru.himukai.multiversecards.domain.player.Player;
import ru.himukai.multiversecards.domain.player.PlayerId;
import ru.himukai.multiversecards.service.PlayerService;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CardsCommandTest {

    @Test
    void showsPlayerCashAndNextUpgradePricesInCollection() {
        CardTemplate template = new CardTemplate(new TemplateId("test_card"), "Test card", "Test",
                Rarity.RARE, new Stats(10, 5, 3), false);
        OwnedCard card = new OwnedCard(template, new Boosts(1, 1, 0), 4, Instant.EPOCH);
        Player player = new Player(new PlayerId(1), "Player", 500,
                new CardCollection(List.of(card)));
        CardsCommand command = new CardsCommand(playerService(player), upgradeRules());

        String text = command.execute(new CommandContext("tg:1", List.of())).text();

        assertTrue(text.contains("💰 Коины: 500"));
        assertTrue(text.contains("Улучшение: 14 🔹 / 190 💰"));
    }

    @Test
    void showsPriceForEachCardUsingItsRarityAndCurrentLevel() {
        OwnedCard rareAtLevelTwo = card("rare", Rarity.RARE, new Boosts(1, 1, 0));
        OwnedCard divineAtLevelZero = card("divine", Rarity.DIVINE, Boosts.NONE);
        Player player = new Player(new PlayerId(1), "Player", 500,
                new CardCollection(List.of(rareAtLevelTwo, divineAtLevelZero)));
        CardsCommand command = new CardsCommand(playerService(player), upgradeRules());

        String text = command.execute(new CommandContext("tg:1", List.of())).text();

        assertTrue(text.indexOf("💰 Коины: 500") < text.indexOf("• Test rare +2"));
        assertTrue(text.contains("Улучшение: 14 🔹 / 190 💰"));
        assertTrue(text.contains("Улучшение: 2 🔹 / 100 💰"));
    }

    @Test
    void showsPlayerCashEvenWhenCollectionIsEmpty() {
        Player player = new Player(new PlayerId(1), "Player", 500, new CardCollection());
        CardsCommand command = new CardsCommand(playerService(player), upgradeRules());

        String text = command.execute(new CommandContext("tg:1", List.of())).text();

        assertTrue(text.contains("💰 Коины: 500"));
    }

    @Test
    void asksToStartWhenPlayerDoesNotExist() {
        CardsCommand command = new CardsCommand(playerService(null), upgradeRules());

        String text = command.execute(new CommandContext("tg:1", List.of())).text();

        assertEquals("Сначала начни игру командой /start [имя].", text);
    }

    @Test
    void rejectsMoreThanOneArgument() {
        CardsCommand command = new CardsCommand(playerService(playerWith(card("test", Rarity.RARE, Boosts.NONE))), upgradeRules());

        String text = command.execute(new CommandContext("tg:1", List.of("test", "extra"))).text();

        assertEquals("Формат: /cards [id]", text);
    }

    @Test
    void returnsPhotoForOwnedCardById() {
        CardsCommand command = new CardsCommand(playerService(playerWith(card("test", Rarity.RARE, Boosts.NONE))), upgradeRules());

        var response = command.execute(new CommandContext("tg:1", List.of("test")));

        assertNotNull(response.photoResource());
        assertTrue(response.keyboard().isEmpty());
        assertTrue(response.text().contains("ID: test"));
    }

    @Test
    void reportsWhenRequestedCardIsNotOwned() {
        CardsCommand command = new CardsCommand(playerService(playerWith(card("test", Rarity.RARE, Boosts.NONE))), upgradeRules());

        String text = command.execute(new CommandContext("tg:1", List.of("missing"))).text();

        assertEquals("Карточка с ID «missing» не найдена в твоей коллекции.", text);
    }

    private static Player playerWith(OwnedCard card) {
        return new Player(new PlayerId(1), "Player", 500, new CardCollection(List.of(card)));
    }

    private static OwnedCard card(String id, Rarity rarity, Boosts boosts) {
        CardTemplate template = new CardTemplate(new TemplateId(id), "Test " + id, "Test",
                rarity, new Stats(10, 5, 3), false);
        return new OwnedCard(template, boosts, 4, Instant.EPOCH);
    }

    private static PlayerService playerService(Player player) {
        return new PlayerService() {
            @Override
            public Player start(PlayerId id, String name) {
                throw new UnsupportedOperationException();
            }

            @Override
            public Optional<Player> find(PlayerId id) {
                return Optional.ofNullable(player);
            }

            @Override
            public Optional<Player> rename(PlayerId id, String name) {
                throw new UnsupportedOperationException();
            }
        };
    }

    private static UpgradeRules upgradeRules() {
        return new UpgradeRules(new UpgradeBalance(
                21,
                new UpgradeBalance.StatPercentages(BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO),
                new UpgradeBalance.GoldCost(100, 25, 10),
                Map.of(
                        Rarity.COMMON, 20, Rarity.UNCOMMON, 17, Rarity.RARE, 14,
                        Rarity.EPIC, 11, Rarity.MYTHIC, 8, Rarity.LEGENDARY, 5, Rarity.DIVINE, 2),
                1));
    }
}
