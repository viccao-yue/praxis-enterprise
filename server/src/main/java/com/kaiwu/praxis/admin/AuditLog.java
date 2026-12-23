package com.kaiwu.praxis.admin;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

/**
 * The organization's operation record ({@code audit_events}). Every feature writes through this
 * service instead of reaching into a controller or inserting rows itself.
 */
@Service
public class AuditLog {
    private static final int RECENT_LIMIT = 100;

    public record Event(
            String id, String actorId, String action, String targetId, Instant occurredAt) {}

    private final JdbcTemplate db;

    public AuditLog(JdbcTemplate db) {
        this.db = db;
    }

    /**
     * Records {@code action} by {@code actor}. A change calls this inside its transaction, so the
     * record commits or rolls back with the change. Viewing a secret or a session has no
     * transaction: the caller records first and returns the value only afterwards, so a view that
     * cannot be recorded is refused.
     */
    public void record(AuthService.Actor actor, String action, String targetId) {
        db.update(
                "insert into audit_events(id,organization_id,actor_id,action,target_id,occurred_at) values (?,?,?,?,?,?)",
                UUID.randomUUID().toString(),
                actor.organizationId(),
                actor.id(),
                action,
                targetId,
                Timestamp.from(Instant.now()));
    }

    /** The newest events of one organization, newest first. */
    public List<Event> recent(String organizationId) {
        return db.query(
                "select id,actor_id,action,target_id,occurred_at from audit_events where organization_id=? order by occurred_at desc limit "
                        + RECENT_LIMIT,
                (rs, n) ->
                        new Event(
                                rs.getString("id"),
                                rs.getString("actor_id"),
                                rs.getString("action"),
                                rs.getString("target_id"),
                                rs.getTimestamp("occurred_at").toInstant()),
                organizationId);
    }
}
