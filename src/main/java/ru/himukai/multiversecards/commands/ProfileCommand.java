package ru.himukai.multiversecards.commands;

import ru.himukai.multiversecards.core.Button;
import ru.himukai.multiversecards.core.Command;
import ru.himukai.multiversecards.core.CommandContext;
import ru.himukai.multiversecards.core.Keyboard;
import ru.himukai.multiversecards.core.Response;
import ru.himukai.multiversecards.service.PlayerService;

import java.util.List;

public final class ProfileCommand implements Command {
    private final PlayerService players;
    public ProfileCommand(PlayerService players) { this.players = players; }
    public String name() { return "profile"; }
    public String description() { return "Показать профиль игрока"; }

    public Response execute(CommandContext ctx) {
        var player = players.find(MenuCommand.playerId(ctx.userId()));
        if (player.isEmpty()) return Response.text("Сначала зарегистрируйся командой /start.");
        var p = player.get();
        return Response.update("👤 " + MenuCommand.escape(p.name())
                + "\n🆔 Telegram ID: <code>" + p.id().value() + "</code>\n💰 Баланс: " + p.cash() + " коинов",
                new Keyboard(List.of(List.of(Button.command("✏️ Изменить имя", "name")),
                        List.of(Button.command("⬅️ Назад", "menu")))));
    }
}
