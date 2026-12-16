package ru.himukai.multiversecards.commands;

import ru.himukai.multiversecards.core.Command;
import ru.himukai.multiversecards.core.CommandContext;
import ru.himukai.multiversecards.core.Response;
import ru.himukai.multiversecards.core.Button;
import ru.himukai.multiversecards.core.Keyboard;
import ru.himukai.multiversecards.domain.card.Rarity;
import ru.himukai.multiversecards.domain.card.CardTemplate;
import ru.himukai.multiversecards.domain.card.Stats;
import ru.himukai.multiversecards.domain.card.TemplateId;
import ru.himukai.multiversecards.domain.card.UpgradeRules;
import ru.himukai.multiversecards.domain.player.OwnedCard;
import ru.himukai.multiversecards.domain.player.Player;
import ru.himukai.multiversecards.domain.player.PlayerId;
import ru.himukai.multiversecards.service.PlayerService;
import ru.himukai.multiversecards.wiki.CharacterInfo;
import ru.himukai.multiversecards.wiki.CharacterInfoService;
import ru.himukai.multiversecards.wiki.MediaWikiCharacterInfoService;

import java.util.Objects;
import java.util.Optional;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

public final class CardsCommand implements Command {

    private final PlayerService players;
    private final UpgradeRules upgradeRules;
    private final CharacterInfoService characterInfo;

    public CardsCommand(PlayerService players, UpgradeRules upgradeRules) {
        this(players, upgradeRules, new MediaWikiCharacterInfoService());
    }

    public CardsCommand(PlayerService players, UpgradeRules upgradeRules, CharacterInfoService characterInfo) {
        this.players = Objects.requireNonNull(players, "players");
        this.upgradeRules = Objects.requireNonNull(upgradeRules, "upgradeRules");
        this.characterInfo = Objects.requireNonNull(characterInfo, "characterInfo");
    }

    @Override
    public String name() {
        return "cards";
    }

    @Override
    public String description() {
        return "Посмотреть коллекцию или открыть карточку по ID";
    }

    @Override
    public String usage() {
        return "/cards [id]";
    }

    @Override
    public Response execute(CommandContext ctx) {
        Optional<Player> player = players.find(playerId(ctx.userId()));
        if (player.isEmpty()) {
            return Response.text("Сначала начни игру командой /start [имя].");
        }
        if (!ctx.args().isEmpty() && ctx.args().get(0).equalsIgnoreCase("page")) {
            int page = 0;
            try {
                if (ctx.args().size() > 2) page = Integer.parseInt(ctx.args().get(2));
            } catch (NumberFormatException e) { return Response.text("Номер страницы должен быть числом."); }
            if (ctx.args().size() > 1) return cardsInUniverse(player.get(), ctx.args().get(1), page);
            return universes(player.get());
        }
        if (!ctx.args().isEmpty() && ctx.args().get(0).equalsIgnoreCase("universe")) {
            if (ctx.args().size() != 2) return Response.text("Не удалось открыть вселенную.");
            return cardsInUniverse(player.get(), ctx.args().get(1), 0);
        }
        if (!ctx.args().isEmpty() && ctx.args().get(0).equalsIgnoreCase("view")) {
            if (ctx.args().size() != 2) return Response.text("Формат: /cards view <id>");
            return cardView(player.get(), ctx.args().get(1));
        }
        if (!ctx.args().isEmpty() && ctx.args().get(0).equalsIgnoreCase("character")) {
            if (ctx.args().size() != 2) return Response.text("Формат: /cards character <id>");
            return characterInfo(player.get(), ctx.args().get(1));
        }
        if (ctx.args().size() > 1) {
            return Response.text("Формат: /cards [id]");
        }
        if (!ctx.args().isEmpty()) {
            String id = ctx.args().get(0);
            Optional<OwnedCard> owned = player.get().cards().find(new TemplateId(id));
            if (owned.isEmpty()) {
                return Response.text("Карточка с ID «" + id + "» не найдена в твоей коллекции.");
            }
            CardTemplate card = owned.get().template();
            Stats stats = upgradeRules.upgraded(card.baseStats(), owned.get().boosts());
            String caption =
                    "🃏 Name: " + owned.get().displayName() + "\n🔮 Universe: " + card.universe()
                    + "\n⭐ Rarity: " + card.rarity()
                    + "\n💠 ID: " + card.id().value() + "\n" + statsLine(stats);
            return Response.photo(caption, card.imageResource());
        }
        return universes(player.get());
    }

    private Response universes(Player player) {
        Map<String, Long> counts = player.cards().all().stream()
                .collect(java.util.stream.Collectors.groupingBy(
                        owned -> owned.template().universe(), java.util.TreeMap::new,
                        java.util.stream.Collectors.counting()));
        StringBuilder text = new StringBuilder("💰 Баланс: " + player.cash() + " коинов");
        if (counts.isEmpty()) text.append("\nКоллекция пока пуста.");
        List<List<Button>> rows = new ArrayList<>();
        for (var entry : counts.entrySet()) {
            rows.add(List.of(Button.command("🌌 " + entry.getKey() + " · " + entry.getValue(),
                    "cards", "universe", entry.getKey())));
        }
        rows.add(List.of(Button.command("⬅️ Назад", "menu")));
        return Response.update(text.toString(), new Keyboard(rows));
    }

    private Response cardsInUniverse(Player player, String universe, int requestedPage) {
        List<OwnedCard> cards = player.cards().all().stream()
                .filter(owned -> owned.template().universe().equals(universe)).toList();
        if (cards.isEmpty()) return universes(player);
        int pageSize = 5;
        int pages = Math.max(1, (cards.size() + pageSize - 1) / pageSize);
        int page = Math.max(0, Math.min(requestedPage, pages - 1));
        StringBuilder text = new StringBuilder("🌌 " + MenuCommand.escape(universe) + " · "
                + (page + 1) + "/" + pages + "\n💰 Баланс: " + player.cash() + " коинов");
        List<List<Button>> rows = new ArrayList<>();
        for (int i = page * pageSize; i < Math.min(cards.size(), (page + 1) * pageSize); i++) {
            OwnedCard owned = cards.get(i);
            rows.add(List.of(Button.command("🃏 " + owned.displayName() + " · "
                    + rarityLabel(owned.template().rarity()), "cards", "view", owned.templateId().value())));
        }
        List<Button> navigation = new ArrayList<>();
        if (page > 0) navigation.add(Button.command("⬅️", "cards", "page", universe, String.valueOf(page - 1)));
        if (page + 1 < pages) navigation.add(Button.command("➡️", "cards", "page", universe, String.valueOf(page + 1)));
        if (!navigation.isEmpty()) rows.add(navigation);
        rows.add(List.of(Button.command("⬅️ Назад", "cards")));
        return Response.update(text.toString(), new Keyboard(rows));
    }

    private Response cardView(Player player, String id) {
        Optional<OwnedCard> found = player.cards().find(new TemplateId(id));
        if (found.isEmpty()) return Response.update("Карточка с ID «" + id + "» не найдена в коллекции.",
                new Keyboard(List.of(List.of(Button.command("К коллекции", "cards")))));
        OwnedCard owned = found.get();
        CardTemplate card = owned.template();
        Stats stats = upgradeRules.upgraded(card.baseStats(), owned.boosts());
        String text = "🃏 " + MenuCommand.escape(owned.displayName()) + "\nВселенная: "
                + MenuCommand.escape(card.universe()) + "\nРедкость: " + card.rarity()
                + "\nID: <code>" + card.id().value() + "</code>\n" + statsLine(stats)
                + "\nУровень улучшения: " + owned.upgradeLevel()
                + "\nОсколки: " + owned.shards() + " · Следующее улучшение: "
                + upgradeRules.goldCost(owned.upgradeLevel()) + " коинов / "
                + upgradeRules.shardCost(card.rarity()) + " осколков";
        return Response.photoWithKeyboard(text, card.imageResource(), new Keyboard(List.of(
                List.of(Button.command("✨ Улучшить", "upgrade", "ui", card.id().value())),
                List.of(Button.command("ℹ️ О персонаже", "cards", "character", card.id().value())),
                List.of(Button.command("⬅️ Назад", "cards", "universe", card.universe())))));
    }

    private Response characterInfo(Player player, String id) {
        Optional<OwnedCard> found = player.cards().find(new TemplateId(id));
        if (found.isEmpty()) return Response.update("Карточка с ID «" + id + "» не найдена в коллекции.",
                new Keyboard(List.of(List.of(Button.command("К коллекции", "cards")))));
        OwnedCard owned = found.get();
        CardTemplate card = owned.template();
        String title = "ℹ️ <b>" + MenuCommand.escape(card.name()) + "</b>\nВселенная: "
                + MenuCommand.escape(card.universe()) + "\nРедкость карты: " + card.rarity() + "\n\n";
        try {
            Optional<CharacterInfo> info = characterInfo.find(card.name());
            if (info.isPresent()) {
                CharacterInfo article = info.get();
                title += MenuCommand.escape(article.extract())
                        + "\n\n<a href=\"" + article.source().toASCIIString() + "\">Источник: Wikipedia ("
                        + article.language().toUpperCase(java.util.Locale.ROOT) + ")</a>";
            } else {
                title += "Подтверждённая статья о персонаже не найдена.";
            }
        } catch (RuntimeException ex) {
            title += "Не удалось загрузить информацию о персонаже. Попробуй позже.";
        }
        return Response.update(title, new Keyboard(List.of(
                List.of(Button.command("К карточке", "cards", "view", card.id().value())))));
    }

    private static String rarityLabel(Rarity rarity) { return rarity.name(); }

    private static String statsLine(Stats stats) {
        return "❤️ Health: " + stats.hp() +
               "\n⚔️ Strength: " + stats.st() +
               "\n🛡️ Defense: " + stats.df();
    }

    private static PlayerId playerId(String userId) {
        return new PlayerId(Long.parseLong(userId.substring(userId.indexOf(':') + 1)));
    }
}
