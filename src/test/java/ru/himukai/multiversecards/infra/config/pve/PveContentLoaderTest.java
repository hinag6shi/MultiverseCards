package ru.himukai.multiversecards.infra.config.pve;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.Set;
import java.util.Objects;

import ru.himukai.multiversecards.infra.config.CardJsonLoader;

import static org.junit.jupiter.api.Assertions.*;

class PveContentLoaderTest {
    private static final ObjectMapper JSON = new ObjectMapper();
    private static final String ENEMIES = "{\"enemies\":[{\"id\":\"enemy.one\",\"name\":\"Enemy\",\"rarity\":\"ENEMY\",\"hp\":10,\"st\":2,\"df\":1,\"image\":\"pve/enemies/enemy.png\"}]}";
    private static final String CAMPAIGN = "{\"campaigns\":[{\"id\":\"sanrio\",\"universe\":\"Sanrio\",\"squadSize\":2,\"stages\":[{\"id\":\"1\",\"enemyId\":\"enemy.one\",\"type\":\"NORMAL\",\"label\":\"Normal\",\"goldMin\":1,\"goldMax\":3,\"guaranteedCards\":[],\"drops\":[{\"cardId\":\"sanrio.card\",\"probability\":0.4}]}]}]}";

    @Test void loadsConfigurableSquadAndStageListAndValidReferences() {
        var content = load(CAMPAIGN, ENEMIES);
        assertEquals(2, content.campaigns().getFirst().squadSize());
        assertEquals("enemy.one", content.campaigns().getFirst().stages().getFirst().enemyId());
    }

    @Test void rejectsMissingEnemyReference() {
        assertInvalid(CAMPAIGN.replace("enemy.one", "missing"), ENEMIES, "неизвестный enemy ID");
    }

    @Test void rejectsCardReferenceMissingFromCatalog() {
        assertInvalid(CAMPAIGN, ENEMIES, "неизвестный card ID");
    }

    @Test void rejectsProbabilitySumAboveOne() {
        String invalid = CAMPAIGN.replace("0.4", "1.1");
        assertInvalid(invalid, ENEMIES, "probability должен быть");
    }

    @Test void rejectsInvalidGoldRange() {
        String invalid = CAMPAIGN.replace("\"goldMin\":1,\"goldMax\":3", "\"goldMin\":4,\"goldMax\":3");
        assertInvalid(invalid, ENEMIES, "goldMin больше goldMax");
    }

    @Test void loadsApprovedSanrioProductionResourcesAndCurrentCardIds() throws Exception {
        var cardIds = CardJsonLoader.load(JSON).stream().map(card -> card.id().value()).collect(java.util.stream.Collectors.toSet());
        var loader = getClass().getClassLoader();
        try (var campaigns = Objects.requireNonNull(loader.getResourceAsStream("pve/campaigns/sanrio.json"));
             var enemies = Objects.requireNonNull(loader.getResourceAsStream("pve/enemies/enemies.json"))) {
            var content = PveContentLoader.load(campaigns, enemies, cardIds, JSON);
            assertEquals(5, content.campaigns().getFirst().stages().size());
            var boss = content.enemies().stream().filter(e -> e.id().equals("sanrio_kuromi_monster")).findFirst().orElseThrow();
            assertEquals("ENEMY", boss.rarity());
            assertEquals("DIVINE", boss.hiddenRarity());
            assertEquals(520, boss.hp());
            assertEquals("sanrio_kuromi_monster.jpg", boss.image().substring(boss.image().lastIndexOf('/') + 1));
            for (var enemy : content.enemies()) {
                assertNotNull(loader.getResource(enemy.image()), "missing image " + enemy.image());
                assertEquals("ENEMY", enemy.rarity());
            }
        }
    }

    @Test void rejectsInvalidHiddenRarity() {
        String invalidEnemies = ENEMIES.replace("\"rarity\":\"ENEMY\"", "\"rarity\":\"ENEMY\",\"hiddenRarity\":\"SECRET\"");
        assertInvalid(CAMPAIGN, invalidEnemies, "hiddenRarity должен быть");
    }

    private static PveContentLoader.Content load(String c, String e) {
        return PveContentLoader.load(stream(c), stream(e), Set.of("sanrio.card"), JSON);
    }
    private static void assertInvalid(String c, String e, String fragment) {
        IllegalArgumentException error = assertThrows(IllegalArgumentException.class,
                () -> PveContentLoader.load(stream(c), stream(e), Set.of(), JSON));
        assertTrue(error.toString().contains(fragment) || error.getCause().toString().contains(fragment), error.toString());
    }
    private static ByteArrayInputStream stream(String value) { return new ByteArrayInputStream(value.getBytes(StandardCharsets.UTF_8)); }
}
