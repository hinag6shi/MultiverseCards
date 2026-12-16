package ru.himukai.multiversecards.commands;

import org.junit.jupiter.api.Test;
import ru.himukai.multiversecards.core.CommandContext;
import ru.himukai.multiversecards.domain.player.CardCollection;
import ru.himukai.multiversecards.domain.player.Player;
import ru.himukai.multiversecards.domain.player.PlayerId;
import ru.himukai.multiversecards.service.PlayerService;

import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;

class MenuCommandTest {
    @Test
    void menuShowsOnlyImplementedSectionsAndPlayerSummary() {
        Player player = new Player(new PlayerId(22), "Ada", 125, new CardCollection());
        PlayerService service = new PlayerService() {
            public Player start(PlayerId id, String name) { return player; }
            public Optional<Player> find(PlayerId id) { return Optional.of(player); }
            public Optional<Player> rename(PlayerId id, String name) { return Optional.of(player); }
        };

        var response = new MenuCommand(service).execute(new CommandContext("tg:22", List.of()));

        assertEquals("👤 Ada\n💰 Баланс: 125 коинов", response.text());
        assertEquals(4, response.keyboard().rows().size());
        assertEquals("/profile", response.keyboard().rows().get(0).get(0).commandText());
        assertEquals("/cards", response.keyboard().rows().get(1).get(0).commandText());
        assertEquals("/daily", response.keyboard().rows().get(2).get(0).commandText());
        assertEquals("/pve", response.keyboard().rows().get(3).get(0).commandText());
        assertEquals(ru.himukai.multiversecards.core.Response.RenderMode.UPDATE, response.renderMode());
    }
}
