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
import ru.himukai.multiversecards.wiki.CharacterInfo;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.net.URI;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CardsCommandTest {

    @Test
    void showsPlayerCashAndCollectionNavigation() {
        CardTemplate template = new CardTemplate(new TemplateId("test_card"), "Test card", "Test",
                Rarity.RARE, new Stats(10, 5, 3), false);
        OwnedCard card = new OwnedCard(template, new Boosts(1, 1, 0), 4, Instant.EPOCH);
        Player player = new Player(new PlayerId(1), "Player", 500,
                new CardCollection(List.of(card)));
        CardsCommand command = new CardsCommand(playerService(player), upgradeRules());

        String text = command.execute(new CommandContext("tg:1", List.of())).text();

        assertTrue(text.contains("💰 Баланс: 500"));
        assertEquals("/cards universe Test", command.execute(new CommandContext("tg:1", List.of()))
                .keyboard().rows().get(0).get(0).commandText());
        var cards = command.execute(new CommandContext("tg:1", List.of("universe", "Test")));
        assertTrue(cards.keyboard().rows().get(0).get(0).label().contains("Test card +2 · RARE"));
    }

    @Test
    void showsUpgradePriceWhenViewingEachCard() {
        OwnedCard rareAtLevelTwo = card("rare", Rarity.RARE, new Boosts(1, 1, 0));
        OwnedCard divineAtLevelZero = card("divine", Rarity.DIVINE, Boosts.NONE);
        Player player = new Player(new PlayerId(1), "Player", 500,
                new CardCollection(List.of(rareAtLevelTwo, divineAtLevelZero)));
        CardsCommand command = new CardsCommand(playerService(player), upgradeRules());

        var rareResponse = command.execute(new CommandContext("tg:1", List.of("view", "rare")));
        String text = rareResponse.text();
        assertTrue(text.contains("190 коинов / 14 осколков"));
        assertNotNull(rareResponse.photoResource());
        assertEquals("/upgrade ui rare", rareResponse.keyboard().rows().get(0).get(0).commandText());
        text = command.execute(new CommandContext("tg:1", List.of("view", "divine"))).text();
        assertTrue(text.contains("100 коинов / 2 осколков"));
    }

    @Test
    void opensSourcedCharacterDescriptionFromCardViewAndReturnsToCard() {
        OwnedCard card = card("hello", Rarity.COMMON, Boosts.NONE);
        CardsCommand command = new CardsCommand(playerService(playerWith(card)), upgradeRules(),
                name -> Optional.of(new CharacterInfo("Test character", "Описание персонажа.",
                        URI.create("https://en.wikipedia.org/wiki/Test_character"), "en")));

        var cardResponse = command.execute(new CommandContext("tg:1", List.of("view", "hello")));
        assertEquals("/cards character hello", cardResponse.keyboard().rows().get(1).getFirst().commandText());
        var info = command.execute(new CommandContext("tg:1", List.of("character", "hello")));

        assertTrue(info.text().contains("Описание персонажа."));
        assertTrue(info.text().contains("Источник: Wikipedia (EN)"));
        assertEquals("/cards view hello", info.keyboard().rows().getFirst().getFirst().commandText());
    }

    @Test
    void showsPlayerCashEvenWhenCollectionIsEmpty() {
        Player player = new Player(new PlayerId(1), "Player", 500, new CardCollection());
        CardsCommand command = new CardsCommand(playerService(player), upgradeRules());

        String text = command.execute(new CommandContext("tg:1", List.of())).text();

        assertTrue(text.contains("💰 Баланс: 500"));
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
