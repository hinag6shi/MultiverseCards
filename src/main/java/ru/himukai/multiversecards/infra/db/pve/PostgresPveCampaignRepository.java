package ru.himukai.multiversecards.infra.db.pve;

import javax.sql.DataSource;
import java.sql.*;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.*;

import static ru.himukai.multiversecards.infra.db.pve.PveCampaignRepository.*;

public final class PostgresPveCampaignRepository implements PveCampaignRepository {
    private final DataSource dataSource;

    public PostgresPveCampaignRepository(DataSource dataSource) { this.dataSource = Objects.requireNonNull(dataSource); }

    @Override public CampaignState load(long playerId, String campaignId) {
        try (Connection c = dataSource.getConnection()) {
            String current = null;
            try (PreparedStatement p = c.prepareStatement("SELECT current_stage_id FROM pve_campaign_progress WHERE player_id=? AND campaign_id=?")) {
                p.setLong(1, playerId); p.setString(2, campaignId);
                try (ResultSet r=p.executeQuery()) { if(r.next()) current=r.getString(1); }
            }
            if(current==null) return null;
            List<String> formation=new ArrayList<>();
            try(PreparedStatement p=c.prepareStatement("SELECT template_id FROM pve_campaign_formation WHERE player_id=? AND campaign_id=? ORDER BY slot")) {
                p.setLong(1,playerId);p.setString(2,campaignId);try(ResultSet r=p.executeQuery()){while(r.next())formation.add(r.getString(1));}
            }
            Map<String,CardHp> hp=new HashMap<>();
            try(PreparedStatement p=c.prepareStatement("SELECT template_id,hp,max_hp FROM pve_campaign_card_hp WHERE player_id=? AND campaign_id=?")) {
                p.setLong(1,playerId);p.setString(2,campaignId);try(ResultSet r=p.executeQuery()){while(r.next())hp.put(r.getString(1),new CardHp(r.getInt(2),r.getInt(3)));}
            }
            Map<String,StageState> stages=new HashMap<>();
            try(PreparedStatement p=c.prepareStatement("SELECT stage_id,victories,cooldown_until,locked_after_loss FROM pve_stage_progress WHERE player_id=? AND campaign_id=?")) {
                p.setLong(1,playerId);p.setString(2,campaignId);try(ResultSet r=p.executeQuery()){while(r.next()){OffsetDateTime until=r.getObject(3,OffsetDateTime.class);stages.put(r.getString(1),new StageState(r.getInt(2),until==null?null:until.toInstant(),r.getBoolean(4)));}}
            }
            return new CampaignState(current,formation,hp,stages);
        } catch(SQLException e) { throw failure("load campaign",e); }
    }

    @Override public void saveFormation(long playerId,String campaignId,String currentStageId,List<String> cards,Map<String,CardHp> hp) {
        Objects.requireNonNull(cards); Objects.requireNonNull(hp);
        try(Connection c=dataSource.getConnection()) { c.setAutoCommit(false); try {
            try(PreparedStatement p=c.prepareStatement("INSERT INTO pve_campaign_progress VALUES(?,?,?) ON CONFLICT(player_id,campaign_id) DO UPDATE SET current_stage_id=EXCLUDED.current_stage_id")) {p.setLong(1,playerId);p.setString(2,campaignId);p.setString(3,currentStageId);p.executeUpdate();}
            try(PreparedStatement p=c.prepareStatement("DELETE FROM pve_campaign_formation WHERE player_id=? AND campaign_id=?")){p.setLong(1,playerId);p.setString(2,campaignId);p.executeUpdate();}
            try(PreparedStatement p=c.prepareStatement("INSERT INTO pve_campaign_formation(player_id,campaign_id,slot,template_id) VALUES(?,?,?,?)")){for(int i=0;i<cards.size();i++){p.setLong(1,playerId);p.setString(2,campaignId);p.setInt(3,i);p.setString(4,cards.get(i));p.addBatch();}p.executeBatch();}
            try(PreparedStatement p=c.prepareStatement("INSERT INTO pve_campaign_card_hp(player_id,campaign_id,template_id,hp,max_hp) VALUES(?,?,?,?,?) ON CONFLICT(player_id,campaign_id,template_id) DO UPDATE SET hp=EXCLUDED.hp,max_hp=EXCLUDED.max_hp")){for(var e:hp.entrySet()){p.setLong(1,playerId);p.setString(2,campaignId);p.setString(3,e.getKey());p.setInt(4,e.getValue().hp());p.setInt(5,e.getValue().maxHp());p.addBatch();}p.executeBatch();}
            c.commit();
        }catch(Exception e){c.rollback();throw e;}}catch(Exception e){throw failure("save formation",e);}
    }

    @Override public boolean recordVictory(long playerId,String campaignId,String stageId,String nextStageId,UUID rewardKey,long gold,List<CardReward> cards,Instant now,Instant cooldownUntil) {
        if(gold<0)throw new IllegalArgumentException("Negative gold");
        try(Connection c=dataSource.getConnection()){c.setAutoCommit(false);try{
            try(PreparedStatement p=c.prepareStatement("INSERT INTO pve_reward_claims(player_id,reward_key,campaign_id,stage_id) VALUES(?,?,?,?) ON CONFLICT DO NOTHING")){p.setLong(1,playerId);p.setObject(2,rewardKey);p.setString(3,campaignId);p.setString(4,stageId);if(p.executeUpdate()==0){c.rollback();return false;}}
            try(PreparedStatement p=c.prepareStatement("UPDATE players SET cash=cash+? WHERE id=? AND cash<=?")){p.setLong(1,gold);p.setLong(2,playerId);p.setLong(3,Long.MAX_VALUE-gold);if(p.executeUpdate()!=1)throw new SQLException("Player missing or gold overflow");}
            for(CardReward card:cards)try(PreparedStatement p=c.prepareStatement("INSERT INTO player_cards(player_id,template_id,shards) VALUES(?,?,?) ON CONFLICT(player_id,template_id) DO UPDATE SET shards=player_cards.shards+EXCLUDED.shards WHERE player_cards.shards<=?")){p.setLong(1,playerId);p.setString(2,card.cardId());p.setInt(3,card.duplicateShards());p.setInt(4,Integer.MAX_VALUE-card.duplicateShards());if(p.executeUpdate()!=1)throw new SQLException("Card missing from catalog or shard overflow: "+card.cardId());}
            try(PreparedStatement p=c.prepareStatement("INSERT INTO pve_stage_progress(player_id,campaign_id,stage_id,victories,cooldown_until) VALUES(?,?,?,1,?) ON CONFLICT(player_id,campaign_id,stage_id) DO UPDATE SET victories=CASE WHEN pve_stage_progress.victories>=5 THEN 1 ELSE pve_stage_progress.victories+1 END,cooldown_until=CASE WHEN pve_stage_progress.victories>=4 THEN EXCLUDED.cooldown_until ELSE pve_stage_progress.cooldown_until END,locked_after_loss=FALSE")){p.setLong(1,playerId);p.setString(2,campaignId);p.setString(3,stageId);p.setObject(4,cooldownUntil==null?null:cooldownUntil.atOffset(ZoneOffset.UTC));p.executeUpdate();}
            if (nextStageId != null) {
                try (PreparedStatement p = c.prepareStatement("UPDATE pve_stage_progress SET locked_after_loss=FALSE WHERE player_id=? AND campaign_id=? AND stage_id=?")) {
                    p.setLong(1, playerId); p.setString(2, campaignId); p.setString(3, nextStageId); p.executeUpdate();
                }
            }
            try(PreparedStatement p=c.prepareStatement("UPDATE pve_campaign_progress SET current_stage_id=? WHERE player_id=? AND campaign_id=?")){p.setString(1,stageId);p.setLong(2,playerId);p.setString(3,campaignId);p.executeUpdate();}
            c.commit();return true;
        }catch(Exception e){c.rollback();throw e;}}catch(Exception e){throw failure("record victory",e);}
    }

    @Override public void recordDefeat(long playerId,String campaignId,String stageId,String precedingStageId,Instant now) {
        try(Connection c=dataSource.getConnection()){c.setAutoCommit(false);try{
            try(PreparedStatement p=c.prepareStatement("INSERT INTO pve_stage_progress(player_id,campaign_id,stage_id,locked_after_loss) VALUES(?,?,?,?) ON CONFLICT(player_id,campaign_id,stage_id) DO UPDATE SET locked_after_loss=EXCLUDED.locked_after_loss")){p.setLong(1,playerId);p.setString(2,campaignId);p.setString(3,stageId);p.setBoolean(4,precedingStageId!=null);p.executeUpdate();}
            if(precedingStageId!=null)try(PreparedStatement p=c.prepareStatement("UPDATE pve_campaign_progress SET current_stage_id=? WHERE player_id=? AND campaign_id=?")){p.setString(1,precedingStageId);p.setLong(2,playerId);p.setString(3,campaignId);p.executeUpdate();}
            try(PreparedStatement p=c.prepareStatement("UPDATE pve_campaign_card_hp h SET hp=h.max_hp FROM pve_campaign_formation f WHERE f.player_id=h.player_id AND f.campaign_id=h.campaign_id AND f.template_id=h.template_id AND h.player_id=? AND h.campaign_id=?")){p.setLong(1,playerId);p.setString(2,campaignId);p.executeUpdate();}
            c.commit();
        }catch(Exception e){c.rollback();throw e;}}catch(Exception e){throw failure("record defeat",e);}
    }
    private static IllegalStateException failure(String action,Exception e){return new IllegalStateException("Could not "+action,e);}
}
