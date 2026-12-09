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

class ProfileCommandTest {
    @Test
    void showsPlayerIdentityAndRenameAction() {
        Player player = new Player(new PlayerId(77), "Mira", 430, new CardCollection());
        PlayerService service = new PlayerService() {
            public Player start(PlayerId id, String name) { return player; }
            public Optional<Player> find(PlayerId id) { return Optional.of(player); }
            public Optional<Player> rename(PlayerId id, String name) { return Optional.of(player); }
        };

        var response = new ProfileCommand(service).execute(new CommandContext("tg:77", List.of()));

        assertTrue(response.text().contains("👤 Mira"));
        assertTrue(response.text().contains("Telegram ID: <code>77</code>"));
        assertTrue(response.text().contains("Баланс: 430 коинов"));
        assertEquals("/name", response.keyboard().rows().get(0).get(0).commandText());
    }
}
