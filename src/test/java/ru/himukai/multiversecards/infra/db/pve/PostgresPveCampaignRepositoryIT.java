package ru.himukai.multiversecards.infra.db.pve;

import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import io.github.cdimascio.dotenv.Dotenv;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import ru.himukai.multiversecards.domain.player.PlayerId;
import ru.himukai.multiversecards.infra.db.PostgresPlayerRepository;
import ru.himukai.multiversecards.service.DailyBonusService;
import ru.himukai.multiversecards.service.DefaultPlayerService;

import java.sql.Connection;
import java.sql.Statement;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

class PostgresPveCampaignRepositoryIT {
    private HikariDataSource dataSource;
    private String schema;

    @BeforeEach void setup() throws Exception {
        assumeTrue("true".equalsIgnoreCase(System.getenv("PVE_POSTGRES_IT")), "Set PVE_POSTGRES_IT=true to run against PostgreSQL");
        Dotenv env = Dotenv.configure().ignoreIfMissing().load();
        String host=env.get("DB_HOST","localhost"), port=env.get("DB_PORT","5432"), db=env.get("DB_NAME"), user=env.get("DB_USER"), pass=env.get("DB_PASSWORD");
        HikariConfig config=new HikariConfig(); config.setJdbcUrl("jdbc:postgresql://"+host+":"+port+"/"+db);config.setUsername(user);config.setPassword(pass);
        dataSource=new HikariDataSource(config); schema="pve_it_"+UUID.randomUUID().toString().replace("-","");
        try(Connection c=dataSource.getConnection();Statement s=c.createStatement()){s.execute("CREATE SCHEMA "+schema);}
        dataSource.close(); config.setSchema(schema); dataSource=new HikariDataSource(config);
        Flyway.configure().dataSource(dataSource).schemas(schema).defaultSchema(schema).load().migrate();
    }

    @AfterEach void cleanup() throws Exception {
        if(dataSource!=null){try(Connection c=dataSource.getConnection();Statement s=c.createStatement()){s.execute("DROP SCHEMA IF EXISTS "+schema+" CASCADE");}dataSource.close();}
    }

    @Test void rewardsAreAtomicAndIdempotent() throws Exception {
        try(Connection c=dataSource.getConnection();Statement s=c.createStatement()){
            s.execute("INSERT INTO players(id,name,cash) VALUES(1001,'test',0)");
            s.execute("INSERT INTO card_templates(id,name,universe,rarity,base_hp,base_st,base_df) VALUES('reward','Reward','test','COMMON',10,1,1)");
            s.execute("INSERT INTO player_cards(player_id,template_id) VALUES(1001,'reward')");
        }
        var repo=new PostgresPveCampaignRepository(dataSource);
        repo.saveFormation(1001,"test","s1",List.of("reward"),Map.of("reward",new PveCampaignRepository.CardHp(4,10)));
        UUID key=UUID.randomUUID(); Instant now=Instant.now();
        assertTrue(repo.recordVictory(1001,"test","s1",null,key,20,List.of(new PveCampaignRepository.CardReward("reward",3)),now,now.plusSeconds(7200)));
        assertFalse(repo.recordVictory(1001,"test","s1",null,key,20,List.of(new PveCampaignRepository.CardReward("reward",3)),now,now.plusSeconds(7200)));
        try(Connection c=dataSource.getConnection();Statement s=c.createStatement();var r=s.executeQuery("SELECT p.cash,pc.shards FROM players p JOIN player_cards pc ON pc.player_id=p.id WHERE p.id=1001")){
            assertTrue(r.next());assertEquals(20,r.getLong(1));assertEquals(3,r.getInt(2));
        }
        assertEquals(1,repo.load(1001,"test").stages().get("s1").victories());
    }

    @Test void previousVictoryUnlocksDefeatedSuccessorWithoutResettingItsCooldown() throws Exception {
        try (Connection c = dataSource.getConnection(); Statement s = c.createStatement()) {
            s.execute("INSERT INTO players(id,name,cash) VALUES(1003,'stage-gate',0)");
            s.execute("INSERT INTO card_templates(id,name,universe,rarity,base_hp,base_st,base_df) VALUES('reward3','Reward','test','COMMON',10,1,1)");
            s.execute("INSERT INTO player_cards(player_id,template_id) VALUES(1003,'reward3')");
        }
        var repo = new PostgresPveCampaignRepository(dataSource);
        repo.saveFormation(1003, "campaign", "s1", List.of("reward3"),
                Map.of("reward3", new PveCampaignRepository.CardHp(10, 10)));
        Instant now = Instant.parse("2026-12-16T18:00:00Z");
        Instant cooldownUntil = now.plusSeconds(7200);
        for (int i = 0; i < 5; i++) {
            assertTrue(repo.recordVictory(1003, "campaign", "s2", null, UUID.randomUUID(), 0,
                    List.of(), now, cooldownUntil));
        }
        repo.recordDefeat(1003, "campaign", "s2", "s1", now);
        assertTrue(repo.load(1003, "campaign").stages().get("s2").lockedAfterLoss());
        assertEquals(cooldownUntil, repo.load(1003, "campaign").stages().get("s2").cooldownUntil());

        assertTrue(repo.recordVictory(1003, "campaign", "s1", "s2", UUID.randomUUID(), 0,
                List.of(), now, null));
        var successor = repo.load(1003, "campaign").stages().get("s2");
        assertFalse(successor.lockedAfterLoss());
        assertEquals(cooldownUntil, successor.cooldownUntil());
        var stages = List.of(
                new ru.himukai.multiversecards.infra.config.pve.PveContentLoader.Stage("s1", "e", "NORMAL", "one", 0, 0, List.of(), List.of()),
                new ru.himukai.multiversecards.infra.config.pve.PveContentLoader.Stage("s2", "e", "NORMAL", "two", 0, 0, List.of(), List.of()));
        var progress = repo.load(1003, "campaign");
        var policy = new ru.himukai.multiversecards.service.pve.StageAccessPolicy();
        assertEquals(ru.himukai.multiversecards.service.pve.StageAccessPolicy.Denial.COOLDOWN,
                policy.check(stages, progress, "s2", now));
        assertEquals(ru.himukai.multiversecards.service.pve.StageAccessPolicy.Denial.NONE,
                policy.check(stages, progress, "s2", cooldownUntil));
    }

    @Test void upgradesExistingVersionThreeSchemaAndPreservesPlayerData() throws Exception {
        String oldSchema = "pve_upgrade_it_" + UUID.randomUUID().toString().replace("-", "");
        try (Connection c = dataSource.getConnection(); Statement s = c.createStatement()) {
            s.execute("CREATE SCHEMA " + oldSchema);
        }
        try {
            Flyway.configure().dataSource(dataSource).schemas(oldSchema).defaultSchema(oldSchema)
                    .target("3").load().migrate();
            try (Connection c = dataSource.getConnection(); Statement s = c.createStatement()) {
                s.execute("INSERT INTO " + oldSchema + ".players(id,name,cash) VALUES(1002,'existing',77)");
            }
            Flyway.configure().dataSource(dataSource).schemas(oldSchema).defaultSchema(oldSchema).load().migrate();
            try (Connection c = dataSource.getConnection(); Statement s = c.createStatement();
                 var r = s.executeQuery("SELECT p.name,p.cash,(SELECT max(version) FROM " + oldSchema +
                         ".flyway_schema_history WHERE success) FROM " + oldSchema + ".players p WHERE p.id=1002")) {
                assertTrue(r.next());
                assertEquals("existing", r.getString(1));
                assertEquals(77, r.getLong(2));
                assertEquals("6", r.getString(3));
            }
        } finally {
            try (Connection c = dataSource.getConnection(); Statement s = c.createStatement()) {
                s.execute("DROP SCHEMA IF EXISTS " + oldSchema + " CASCADE");
            }
        }
    }

    @Test void firstDailyBonusIsAvailableAndCooldownSurvivesReload() {
        var player = new PlayerId(1005);
        var repository = new PostgresPlayerRepository(dataSource);
        var players = new DefaultPlayerService(repository);
        players.start(player, "Игрок");
        Instant now = Instant.now().truncatedTo(java.time.temporal.ChronoUnit.MILLIS).plusMillis(1);
        var bonus = new DailyBonusService(repository, Clock.fixed(now, ZoneOffset.UTC), () -> 25);

        assertTrue(bonus.state(player).available());
        assertEquals(0, players.find(player).orElseThrow().cash());
        assertTrue(bonus.claimGold(player, 64).claimed());
        assertFalse(bonus.claimGold(player, 64).claimed());

        var reloaded = new PostgresPlayerRepository(dataSource);
        var restarted = new DefaultPlayerService(reloaded);
        restarted.start(player, "Снова");
        restarted.rename(player, "Новое имя");

        Instant next = now.plusSeconds(86_400);
        assertEquals(next, reloaded.dailyBonusState(player, next.minusSeconds(1)).availableAt());
        assertFalse(reloaded.dailyBonusState(player, next.minusSeconds(1)).available());
        assertEquals(200, restarted.find(player).orElseThrow().cash());
        assertTrue(reloaded.dailyBonusState(player, next).available());
    }

    @Test void registrationDoesNotChangeAnExistingPlayersBonusTimer() throws Exception {
        var player = new PlayerId(1006);
        Instant next = Instant.parse("2026-12-17T18:00:00Z");
        try (Connection c = dataSource.getConnection(); Statement s = c.createStatement()) {
            s.execute("""
                    INSERT INTO players(id, name, cash, daily_bonus_available_at)
                    VALUES (1006, 'existing', 77, '2026-12-17T18:00:00Z')
                    """);
        }
        var repository = new PostgresPlayerRepository(dataSource);
        var players = new DefaultPlayerService(repository);
        players.start(player, "Снова");
        players.rename(player, "Новое имя");

        var state = repository.dailyBonusState(player, next.minusSeconds(1));
        assertEquals(next, state.availableAt());
        assertFalse(state.available());
        assertEquals(77, players.find(player).orElseThrow().cash());
        assertTrue(repository.dailyBonusState(player, next).available());
    }

    @Test void dailyBonusReminderIsReservedAtMostOncePerDay() throws Exception {
        Instant now = Instant.parse("2026-12-16T18:00:00Z");
        try (Connection c = dataSource.getConnection(); Statement s = c.createStatement()) {
            s.execute("INSERT INTO players(id,name,cash) VALUES(1004,'reminder',0)");
            s.execute("UPDATE players SET daily_bonus_available_at='2026-12-16T17:59:00Z' WHERE id=1004");
        }

        var repo = new ru.himukai.multiversecards.infra.db.PostgresPlayerRepository(dataSource);
        assertEquals(List.of(new ru.himukai.multiversecards.domain.player.PlayerId(1004)),
                repo.reserveDailyBonusReminders(now));
        assertTrue(repo.reserveDailyBonusReminders(now.plusSeconds(60)).isEmpty());
        assertEquals(List.of(new ru.himukai.multiversecards.domain.player.PlayerId(1004)),
                repo.reserveDailyBonusReminders(now.plusSeconds(24 * 60 * 60)));
    }
}
