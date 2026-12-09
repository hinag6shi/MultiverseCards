package ru.himukai.multiversecards.commands;

import ru.himukai.multiversecards.core.Button;
import ru.himukai.multiversecards.core.Command;
import ru.himukai.multiversecards.core.CommandContext;
import ru.himukai.multiversecards.core.Keyboard;
import ru.himukai.multiversecards.core.Response;
import ru.himukai.multiversecards.service.DailyBonusService;
import ru.himukai.multiversecards.service.SlotMachine;

import java.time.Clock;
import java.util.List;

public final class DailyBonusCommand implements Command {
    private final DailyBonusService bonuses;
    private final SlotMachine slots;
    private final Clock clock;

    public DailyBonusCommand(DailyBonusService bonuses, SlotMachine slots, Clock clock) {
        this.bonuses = bonuses; this.slots = slots; this.clock = clock;
    }
    public String name() { return "daily"; }
    public String description() { return "Получить ежедневный бонус"; }

    public Response execute(CommandContext ctx) {
        var id = MenuCommand.playerId(ctx.userId());
        if (ctx.args().isEmpty()) {
            var state = bonuses.state(id);
            if (!state.available()) {
                long seconds = Math.max(0, state.availableAt().getEpochSecond() - clock.instant().getEpochSecond());
                return Response.text("Ежедневный бонус ещё не готов. Осталось: "
                        + DailyBonusService.remaining(java.time.Duration.ofSeconds(seconds)) + ".");
            }
            return Response.text("Выбери, какую награду хочешь получить!",
                    new Keyboard(List.of(List.of(Button.command("Золото", "daily", "gold"),
                            Button.command("Крутки", "daily", "spins")))));
        }
        if (ctx.args().size() != 1) return Response.text("Открой ежедневный бонус через /daily.");
        return switch (ctx.args().get(0).toLowerCase()) {
            case "spins" -> Response.text("Крутки появятся в задаче 6. Ежедневная попытка пока сохранена.");
            case "gold" -> claimGold(ctx, id);
            default -> Response.text("Выбери награду через /daily.");
        };
    }

    private Response claimGold(CommandContext ctx, ru.himukai.multiversecards.domain.player.PlayerId id) {
        var state = bonuses.state(id);
        if (!state.available()) {
            long seconds = Math.max(0, state.availableAt().getEpochSecond() - clock.instant().getEpochSecond());
            return Response.text("Ежедневный бонус ещё не готов. Осталось: "
                    + DailyBonusService.remaining(java.time.Duration.ofSeconds(seconds)) + ".");
        }
        int value = slots.spin(ctx.chatId());
        var result = bonuses.claimGold(id, value);
        if (!result.claimed()) return Response.text("Ежедневный бонус уже получен. Попробуй позже.");
        return Response.text("Поздравляю! Начислено " + result.coins() + " золотых коинов.\n"
                + "Следующий бонус будет доступен через 24 часа.");
    }
}
