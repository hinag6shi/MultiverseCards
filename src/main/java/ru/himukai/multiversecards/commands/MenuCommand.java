package ru.himukai.multiversecards.commands;

import ru.himukai.multiversecards.core.Button;
import ru.himukai.multiversecards.core.Command;
import ru.himukai.multiversecards.core.CommandContext;
import ru.himukai.multiversecards.core.Keyboard;
import ru.himukai.multiversecards.core.Response;
import ru.himukai.multiversecards.domain.player.PlayerId;
import ru.himukai.multiversecards.service.PlayerService;

import java.util.List;

public final class MenuCommand implements Command {
    private final PlayerService players;

    public MenuCommand(PlayerService players) { this.players = players; }
    public String name() { return "menu"; }
    public String description() { return "Открыть главное меню"; }

    public Response execute(CommandContext ctx) {
        var player = players.find(playerId(ctx.userId()));
        if (player.isEmpty()) return Response.text("Сначала зарегистрируйся командой /start.");
        var p = player.get();
        Keyboard keyboard = new Keyboard(List.of(
                List.of(Button.command("👤 Профиль", "profile")),
                List.of(Button.command("🗂 Коллекция", "cards")),
                List.of(Button.command("🎁 Ежедневный бонус", "daily")),
                List.of(Button.command("⚔️ PvE-кампании", "pve"))));
        return Response.update("👤 " + escape(p.name())
                + "\n💰 Баланс: " + p.cash() + " коинов", keyboard);
    }

    static PlayerId playerId(String id) { return new PlayerId(Long.parseLong(id.substring(id.indexOf(':') + 1))); }
    static String escape(String text) { return text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;"); }
}
