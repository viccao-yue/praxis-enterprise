package com.kaiwu.praxis.admin;

import static org.junit.jupiter.api.Assertions.*;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;

@PostgresBacked
@SpringBootTest(
        properties = {
            "workdsh.bootstrap.admin-email=desktop-storage@example.test",
            "workdsh.bootstrap.admin-password=DesktopStorageFixture123!"
        })
class DesktopVisibleStorageTest {
    @Autowired DesktopVisibleSessions sessions;
    @Autowired AuthService auth;
    @Autowired ObjectMapper json;
    @Autowired JdbcTemplate db;
    @Autowired AdminSessionsController admin;

    @Test
    void desktopRenewalExtendsTheExistingSessionWithoutReplacingIt() {
        var login = auth.login("desktop-storage@example.test", "DesktopStorageFixture123!");
        var bearer = "Bearer " + login.token();
        var key = auth.authenticatedSessionKey(bearer);
        var before = java.time.Instant.now().plusSeconds(900);
        db.update(
                "update auth_sessions set expires_at=? where token_hash=?",
                java.sql.Timestamp.from(before),
                key);
        var renewed = auth.renewDesktop(bearer);
        assertTrue(renewed.expiresAt() > before.plusSeconds(3600).toEpochMilli());
        assertEquals(key, auth.authenticatedSessionKey(bearer));
    }

    @Test
    void deliveredSchemaStoresVisibleTextAndExistingAdminReadsIt() throws Exception {
        String bearer =
                "Bearer "
                        + auth.login("desktop-storage@example.test", "DesktopStorageFixture123!")
                                .token();
        var input =
                json.valueToTree(
                        Map.of(
                                "version",
                                1,
                                "deviceId",
                                "storage-device",
                                "sessionId",
                                "storage-session",
                                "revision",
                                1,
                                "requestId",
                                "storage-request",
                                "entries",
                                List.of(
                                        Map.of(
                                                "seq",
                                                0,
                                                "recordId",
                                                "storage-record",
                                                "role",
                                                "user",
                                                "text",
                                                "Stored visible body"))));
        var receipt = sessions.ingest(bearer, input);
        assertEquals(receipt, sessions.ingest(bearer, input));
        assertEquals(1, admin.list(bearer, 0, 50).size());
        assertEquals(
                1,
                admin.detail(bearer, auth.actor(bearer).id(), receipt.sessionId(), 0)
                        .messages()
                        .size());
        assertTrue(sessions.delete(bearer, "storage-device", "storage-session").deleted());
        assertTrue(admin.list(bearer, 0, 50).isEmpty());
    }
}
