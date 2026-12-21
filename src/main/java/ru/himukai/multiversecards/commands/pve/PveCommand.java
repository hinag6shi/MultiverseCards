package ru.himukai.multiversecards.commands.pve;

import ru.himukai.multiversecards.core.*;
import ru.himukai.multiversecards.domain.card.TemplateId;
import ru.himukai.multiversecards.domain.card.UpgradeRules;
import ru.himukai.multiversecards.domain.player.PlayerId;
import ru.himukai.multiversecards.domain.pve.BattleRound;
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
    private static final int MAX_ANIMATED_ROUNDS = 8;
    private static final int FRAME_DELAY_MILLIS = 1_400;
    private static final int RESULT_DELAY_MILLIS = 1_800;
    private final PveContentLoader.Content content;
    private final PveCampaignRepository repository;
    private final PlayerService players;
    private final PveService pve;
    private final UpgradeRules upgradeRules;
    private final Clock clock;
    private final StageAccessPolicy access = new StageAccessPolicy();

    public PveCommand(PveContentLoader.Content content, PveCampaignRepository repository,
                      PlayerService players, PveService pve, UpgradeRules upgradeRules, Clock clock) {
        this.content = Objects.requireNonNull(content);
        this.repository = Objects.requireNonNull(repository);
        this.players = Objects.requireNonNull(players);
        this.pve = Objects.requireNonNull(pve);
        this.upgradeRules = Objects.requireNonNull(upgradeRules);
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
            var progress = state == null ? null : state.stages().get(stage.id());
            String prefix = progress != null && progress.victories() > 0
                    ? "✅"
                    : denial == StageAccessPolicy.Denial.NONE ? "🔓" : "🔒";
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
        var campaign = campaign(campaignId);
        var stage = stage(campaign, stageId);
        var state = repository.load(playerId, campaignId);
        if (state == null) throw new IllegalArgumentException("Сначала выбери карты отряда.");
        var player = players.find(new PlayerId(playerId)).orElseThrow(() -> new IllegalArgumentException("Игрок не найден"));
        var enemy = content.enemies().stream().filter(e -> e.id().equals(stage.enemyId())).findFirst().orElseThrow();
        var result = pve.play(playerId, campaignId, stageId, state.formation(), clock.instant());
        List<String> frames = new ArrayList<>();
        frames.add(battleStartFrame(enemy.name(), enemy.hp(), enemy.st(), enemy.df(), player, state));
        List<BattleRound> shownRounds = visibleRounds(result.roundLog());
        for (int i = 0; i < shownRounds.size(); i++) {
            if (result.roundLog().size() > MAX_ANIMATED_ROUNDS && i == MAX_ANIMATED_ROUNDS / 2) {
                frames.add("⏩ Пропущено " + (result.roundLog().size() - MAX_ANIMATED_ROUNDS)
                        + " промежуточных раундов.");
            }
            frames.add(roundFrame(shownRounds.get(i), enemy.name(), enemy.hp(), player));
        }
        List<List<Button>> rows = new ArrayList<>();
        String text;
        if (result.outcome() == ru.himukai.multiversecards.domain.pve.BattleOutcome.VICTORY) {
            text = "🏆 Победа за " + result.rounds() + " раундов! Золото и награды начислены.";
            String nextStageId = nextStage(campaign, stageId);
            if (nextStageId != null) {
                rows.add(List.of(Button.command("➡️ Следующий этап", "pve", "prepare", campaignId, nextStageId)));
            } else {
                text += "\n🏁 Кампания пройдена!";
            }
        } else {
            text = "💥 Поражение. HP отряда восстановлено; этап закрыт до прохождения предыдущего.";
        }
        rows.add(List.of(Button.command("К этапам", "pve", "campaign", campaignId, "0")));
        rows.add(List.of(Button.command("Главное меню", "menu")));
        return Response.animatedUpdate(frames, FRAME_DELAY_MILLIS, RESULT_DELAY_MILLIS, text, new Keyboard(rows));
    }

    private String battleStartFrame(String enemyName, int enemyHp, int enemySt, int enemyDf,
                                    ru.himukai.multiversecards.domain.player.Player player,
                                    PveCampaignRepository.CampaignState state) {
        StringBuilder text = new StringBuilder("⚔️ <b>Начало боя</b>\n👾 ")
                .append(escape(enemyName)).append(" · HP ").append(enemyHp)
                .append(" · ST ").append(enemySt).append(" · DF ").append(enemyDf)
                .append("\n👥 <b>Отряд:</b>");
        for (String id : state.formation()) {
            var owned = player.cards().find(new TemplateId(id)).orElseThrow();
            var stats = upgradeRules.upgraded(owned.template().baseStats(), owned.boosts());
            var savedHp = state.cardHp().get(id);
            int currentHp = savedHp == null ? stats.hp() : Math.min(savedHp.hp(), stats.hp());
            text.append("\n• ").append(escape(owned.displayName())).append(" · HP ")
                    .append(currentHp).append('/').append(stats.hp())
                    .append(" · ST ").append(stats.st()).append(" · DF ").append(stats.df());
        }
        return text.toString();
    }

    private String roundFrame(BattleRound round, String enemyName, int enemyMaxHp,
                              ru.himukai.multiversecards.domain.player.Player player) {
        StringBuilder text = new StringBuilder("<b>Раунд ").append(round.number()).append("</b>");
        if (round.number() == 1) text.append(" · инициатива: ").append(round.squadFirst() ? "отряд" : "враг");
        if (round.squadAttackPerformed()) {
            text.append("\n⚔️ Отряд: ").append(round.squadAttackMissed()
                    ? "промах" : "−" + round.squadDamage() + " HP врага");
        }
        if (round.enemyAttackPerformed()) {
            if (round.enemyAttackMissed()) {
                text.append("\n👾 ").append(escape(enemyName)).append(": промах");
            } else if (round.cardDamage().isEmpty()) {
                text.append("\n👾 ").append(escape(enemyName)).append(": атака не нанесла урона");
            } else {
                text.append("\n👾 ").append(escape(enemyName)).append(": ");
                boolean first = true;
                for (var entry : round.cardDamage().entrySet()) {
                    if (!first) text.append("; ");
                    var card = player.cards().find(new TemplateId(entry.getKey())).orElseThrow();
                    text.append(escape(card.displayName())).append(" −").append(entry.getValue()).append(" HP");
                    first = false;
                }
            }
        }
        text.append("\n👾 ").append(escape(enemyName)).append(" HP: ")
                .append(round.enemyHp()).append('/').append(enemyMaxHp);
        for (var entry : round.remainingCardHp().entrySet()) {
            var card = player.cards().find(new TemplateId(entry.getKey())).orElseThrow();
            text.append("\n❤️ ").append(escape(card.displayName())).append(" HP: ").append(entry.getValue());
        }
        return text.toString();
    }

    private static List<BattleRound> visibleRounds(List<BattleRound> rounds) {
        if (rounds.size() <= MAX_ANIMATED_ROUNDS) return rounds;
        int first = MAX_ANIMATED_ROUNDS / 2;
        int last = MAX_ANIMATED_ROUNDS - first;
        List<BattleRound> visible = new ArrayList<>(MAX_ANIMATED_ROUNDS);
        visible.addAll(rounds.subList(0, first));
        visible.addAll(rounds.subList(rounds.size() - last, rounds.size()));
        return visible;
    }

    private PveContentLoader.Campaign campaign(String id) { return content.campaigns().stream().filter(c -> c.id().equals(id)).findFirst().orElseThrow(() -> new IllegalArgumentException("Кампания не найдена")); }
    private static PveContentLoader.Stage stage(PveContentLoader.Campaign c, String id) { return c.stages().stream().filter(s -> s.id().equals(id)).findFirst().orElseThrow(() -> new IllegalArgumentException("Этап не найден")); }
    private static String nextStage(PveContentLoader.Campaign campaign, String stageId) {
        for (int i = 0; i + 1 < campaign.stages().size(); i++) {
            if (campaign.stages().get(i).id().equals(stageId)) return campaign.stages().get(i + 1).id();
        }
        return null;
    }
    private static int page(List<String> args) { if (args.size() < 3) return 0; try { return Integer.parseInt(args.get(2)); } catch (NumberFormatException e) { return 0; } }
    private Keyboard backToStages(List<String> args) { return args.size() > 1 ? new Keyboard(List.of(List.of(Button.command("К этапам", "pve", "campaign", args.get(1), "0")))) : Keyboard.NONE; }
    private Response usageResponse() { return Response.text("Формат: " + usage()); }
    private static long playerId(String id) { return Long.parseLong(id.substring(id.indexOf(':') + 1)); }
    private static String escape(String text) { return text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;"); }
}
