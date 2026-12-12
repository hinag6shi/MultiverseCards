package ru.himukai.multiversecards.dialogue;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;

import javax.sql.DataSource;
import java.sql.SQLException;
import java.time.Instant;
import java.util.Map;
import java.util.Optional;

public final class PostgresDialogueSessionStore implements DialogueSessionStore {
    private static final TypeReference<Map<String, String>> CONTEXT_TYPE = new TypeReference<>() {};
    private final DataSource dataSource;
    private final ObjectMapper json;

    public PostgresDialogueSessionStore(DataSource dataSource, ObjectMapper json) {
        this.dataSource = dataSource;
        this.json = json;
    }

    @Override public Optional<DialogueSession> find(long userId) {
        try (var connection = dataSource.getConnection();
             var statement = connection.prepareStatement("SELECT state_key, context_json, revision, expires_at FROM dialogue_sessions WHERE user_id = ?")) {
            statement.setLong(1, userId);
            try (var result = statement.executeQuery()) {
                if (!result.next()) return Optional.empty();
                Map<String, String> context = json.readValue(result.getString("context_json"), CONTEXT_TYPE);
                var expires = result.getTimestamp("expires_at");
                return Optional.of(new DialogueSession(userId, DialogueState.valueOf(result.getString("state_key")),
                        context, result.getLong("revision"), expires == null ? null : expires.toInstant()));
            }
        } catch (Exception e) { throw new IllegalStateException("Не удалось прочитать сессию диалога", e); }
    }

    @Override public void save(DialogueSession session) {
        try (var connection = dataSource.getConnection();
             var statement = connection.prepareStatement("""
                     INSERT INTO dialogue_sessions(user_id, state_key, context_json, revision, expires_at, updated_at)
                     VALUES (?, ?, ?::jsonb, ?, ?, now())
                     ON CONFLICT (user_id) DO UPDATE SET state_key=excluded.state_key,
                     context_json=excluded.context_json, revision=excluded.revision,
                     expires_at=excluded.expires_at, updated_at=now()
                     WHERE dialogue_sessions.revision < excluded.revision
                     """)) {
            statement.setLong(1, session.userId());
            statement.setString(2, session.state().name());
            statement.setString(3, json.writeValueAsString(session.context()));
            statement.setLong(4, session.revision());
            statement.setObject(5, session.expiresAt() == null ? null : java.sql.Timestamp.from(session.expiresAt()));
            int rows = statement.executeUpdate();
            if (rows == 0) throw new SQLException("Session revision is stale");
        } catch (Exception e) { throw new IllegalStateException("Не удалось сохранить сессию диалога", e); }
    }
}
