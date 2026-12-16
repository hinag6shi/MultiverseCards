package ru.himukai.multiversecards.infra.db.pve;

import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import io.github.cdimascio.dotenv.Dotenv;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.sql.Connection;
import java.sql.Statement;
import java.time.Instant;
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
        Dotenv env = Dotenv.configure().directory("/home/hinag6shi/Projects/MultiverseCards").ignoreIfMissing().load();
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
        assertTrue(repo.recordVictory(1001,"test","s1",key,20,List.of(new PveCampaignRepository.CardReward("reward",3)),now,now.plusSeconds(7200)));
        assertFalse(repo.recordVictory(1001,"test","s1",key,20,List.of(new PveCampaignRepository.CardReward("reward",3)),now,now.plusSeconds(7200)));
        try(Connection c=dataSource.getConnection();Statement s=c.createStatement();var r=s.executeQuery("SELECT p.cash,pc.shards FROM players p JOIN player_cards pc ON pc.player_id=p.id WHERE p.id=1001")){
            assertTrue(r.next());assertEquals(20,r.getLong(1));assertEquals(3,r.getInt(2));
        }
        assertEquals(1,repo.load(1001,"test").stages().get("s1").victories());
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
                assertEquals("5", r.getString(3));
            }
        } finally {
            try (Connection c = dataSource.getConnection(); Statement s = c.createStatement()) {
                s.execute("DROP SCHEMA IF EXISTS " + oldSchema + " CASCADE");
            }
        }
    }
}
