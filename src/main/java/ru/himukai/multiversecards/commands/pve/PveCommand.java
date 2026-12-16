package ru.himukai.multiversecards.commands.pve;

import ru.himukai.multiversecards.core.*;
import ru.himukai.multiversecards.domain.card.TemplateId;
import ru.himukai.multiversecards.domain.player.PlayerId;
import ru.himukai.multiversecards.infra.config.pve.PveContentLoader;
import ru.himukai.multiversecards.infra.db.pve.PveCampaignRepository;
import ru.himukai.multiversecards.service.PlayerService;
import ru.himukai.multiversecards.service.pve.PveService;
import ru.himukai.multiversecards.service.pve.StageAccessPolicy;

import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/** Telegram-independent campaign, stage and formation navigation. */
public final class PveCommand implements Command {
    private static final int STAGES_PER_PAGE = 10;
    private final PveContentLoader.Content content;
    private final PveCampaignRepository repository;
    private final PlayerService players;
    private final PveService pve;
    private final Clock clock;
    private final StageAccessPolicy access = new StageAccessPolicy();

    public PveCommand(PveContentLoader.Content content, PveCampaignRepository repository,
                      PlayerService players, PveService pve, Clock clock) {
        this.content = Objects.requireNonNull(content);
        this.repository = Objects.requireNonNull(repository);
        this.players = Objects.requireNonNull(players);
        this.pve = Objects.requireNonNull(pve);
        this.clock = Objects.requireNonNull(clock);
    }

    @Override public String name() { return "pve"; }
    @Override public String description() { return "Открыть PvE-кампании"; }
    @Override public String usage() { return "/pve [campaign <id> [page] | prepare <campaign> <stage> | pick <campaign> <stage> <card> | fight <campaign> <stage>]"; }

    @Override public Response execute(CommandContext ctx) {
        long playerId = playerId(ctx.userId());
        var player = players.find(new PlayerId(playerId));
        if (player.isEmpty()) return Response.text("Сначала зарегистрируйся командой /start.");
        List<String> args = ctx.args();
        if (args.isEmpty()) return campaigns();
        try {
            return switch (args.getFirst()) {
                case "campaign" -> args.size() < 2 ? campaigns() : stages(playerId, args.get(1), page(args));
                case "prepare" -> args.size() == 3 ? formation(playerId, args.get(1), args.get(2)) : usageResponse();
                case "pick" -> args.size() == 4 ? pick(playerId, args.get(1), args.get(2), args.get(3)) : usageResponse();
                case "fight" -> args.size() == 3 ? fight(playerId, args.get(1), args.get(2)) : usageResponse();
                default -> usageResponse();
            };
        } catch (IllegalArgumentException ex) {
            return Response.update(escape(ex.getMessage()), backToStages(args));
        } catch (PveService.StageUnavailableException ex) {
            return Response.update("Этап пока недоступен: " + ex.denial(), backToStages(args));
        }
    }

    private Response campaigns() {
        List<List<Button>> rows = new ArrayList<>();
        for (var c : content.campaigns()) rows.add(List.of(Button.command(c.universe() + " · " + c.stages().size() + " этапов", "pve", "campaign", c.id(), "0")));
        rows.add(List.of(Button.command("⬅️ Главное меню", "menu")));
        return Response.update(content.campaigns().isEmpty() ? "Кампании пока недоступны." : "Выбери кампанию:", new Keyboard(rows));
    }

    private Response stages(long playerId, String campaignId, int page) {
        var campaign = campaign(campaignId);
        var state = repository.load(playerId, campaignId);
        int pages = Math.max(1, (campaign.stages().size() + STAGES_PER_PAGE - 1) / STAGES_PER_PAGE);
        int currentPage = Math.max(0, Math.min(page, pages - 1));
        int from = currentPage * STAGES_PER_PAGE;
        int to = Math.min(campaign.stages().size(), from + STAGES_PER_PAGE);
        List<List<Button>> rows = new ArrayList<>();
        for (int i = from; i < to; i++) {
            var stage = campaign.stages().get(i);
            var denial = access.check(campaign.stages(), state, stage.id(), clock.instant());
            var enemy = content.enemies().stream().filter(e -> e.id().equals(stage.enemyId())).findFirst().orElseThrow();
            String prefix = denial == StageAccessPolicy.Denial.NONE ? "🔓" : "🔒";
            rows.add(List.of(Button.command(prefix + " " + (i + 1) + ". " + stage.label()
                    + " · ENEMY: " + enemy.name(), "pve", "prepare", campaignId, stage.id())));
        }
        List<Button> arrows = new ArrayList<>();
        if (currentPage > 0) arrows.add(Button.command("⬅️", "pve", "campaign", campaignId, String.valueOf(currentPage - 1)));
        if (currentPage + 1 < pages) arrows.add(Button.command("➡️", "pve", "campaign", campaignId, String.valueOf(currentPage + 1)));
        if (!arrows.isEmpty()) rows.add(arrows);
        rows.add(List.of(Button.command("⬅️ Кампании", "pve")));
        return Response.update(escape(campaign.universe()) + " · этапы " + (currentPage + 1) + "/" + pages,
                new Keyboard(rows));
    }

    private Response formation(long playerId, String campaignId, String stageId) {
        var campaign = campaign(campaignId);
        var stage = stage(campaign, stageId);
        var state = repository.load(playerId, campaignId);
        var denial = access.check(campaign.stages(), state, stageId, clock.instant());
        if (denial != StageAccessPolicy.Denial.NONE) throw new PveService.StageUnavailableException(denial);
        var player = players.find(new PlayerId(playerId)).orElseThrow(() -> new IllegalArgumentException("Игрок не найден"));
        List<String> selected = state == null ? List.of() : state.formation();
        List<List<Button>> rows = new ArrayList<>();
        player.cards().all().stream().filter(card -> card.template().universe().equals(campaign.universe())).forEach(card -> {
            String id = card.templateId().value();
            boolean chosen = selected.contains(id);
            rows.add(List.of(Button.command((chosen ? "✅ " : "▫️ ") + card.displayName(), "pve", "pick", campaignId, stageId, id)));
        });
        rows.add(List.of(Button.command("Бой · " + selected.size() + "/" + campaign.squadSize(), "pve", "fight", campaignId, stageId)));
        rows.add(List.of(Button.command("⬅️ Этапы", "pve", "campaign", campaignId, "0")));
        return Response.update("⚔️ " + escape(stage.label()) + "\nВыбери ровно " + campaign.squadSize() + " карты.", new Keyboard(rows));
    }

    private Response pick(long playerId, String campaignId, String stageId, String cardId) {
        var campaign = campaign(campaignId);
        var state = repository.load(playerId, campaignId);
        var denial = access.check(campaign.stages(), state, stageId, clock.instant());
        if (denial != StageAccessPolicy.Denial.NONE) throw new PveService.StageUnavailableException(denial);
        var player = players.find(new PlayerId(playerId)).orElseThrow(() -> new IllegalArgumentException("Игрок не найден"));
        var card = player.cards().find(new TemplateId(cardId)).orElseThrow(() -> new IllegalArgumentException("Карта не принадлежит игроку"));
        if (!card.template().universe().equals(campaign.universe())) throw new IllegalArgumentException("Карта из другой вселенной");
        List<String> selected = new ArrayList<>(state == null ? List.of() : state.formation());
        if (!selected.remove(cardId)) {
            if (selected.size() >= campaign.squadSize()) throw new IllegalArgumentException("Отряд уже заполнен; сначала сними карту.");
            selected.add(cardId);
        }
        repository.saveFormation(playerId, campaignId, stageId, selected, state == null ? java.util.Map.of() : state.cardHp());
        return formation(playerId, campaignId, stageId);
    }

    private Response fight(long playerId, String campaignId, String stageId) {
        var state = repository.load(playerId, campaignId);
        if (state == null) throw new IllegalArgumentException("Сначала выбери карты отряда.");
        var result = pve.play(playerId, campaignId, stageId, state.formation(), clock.instant());
        String text = result.outcome() == ru.himukai.multiversecards.domain.pve.BattleOutcome.VICTORY
                ? "🏆 Победа за " + result.rounds() + " раундов! Золото и награды начислены."
                : "💥 Поражение. HP отряда восстановлено; этап закрыт до прохождения предыдущего.";
        return Response.update(text, new Keyboard(List.of(
                List.of(Button.command("К этапам", "pve", "campaign", campaignId, "0")),
                List.of(Button.command("Главное меню", "menu")))));
    }

    private PveContentLoader.Campaign campaign(String id) { return content.campaigns().stream().filter(c -> c.id().equals(id)).findFirst().orElseThrow(() -> new IllegalArgumentException("Кампания не найдена")); }
    private static PveContentLoader.Stage stage(PveContentLoader.Campaign c, String id) { return c.stages().stream().filter(s -> s.id().equals(id)).findFirst().orElseThrow(() -> new IllegalArgumentException("Этап не найден")); }
    private static int page(List<String> args) { if (args.size() < 3) return 0; try { return Integer.parseInt(args.get(2)); } catch (NumberFormatException e) { return 0; } }
    private Keyboard backToStages(List<String> args) { return args.size() > 1 ? new Keyboard(List.of(List.of(Button.command("К этапам", "pve", "campaign", args.get(1), "0")))) : Keyboard.NONE; }
    private Response usageResponse() { return Response.text("Формат: " + usage()); }
    private static long playerId(String id) { return Long.parseLong(id.substring(id.indexOf(':') + 1)); }
    private static String escape(String text) { return text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;"); }
}
