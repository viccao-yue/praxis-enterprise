package com.kaiwu.praxis.admin;

import static org.junit.jupiter.api.Assertions.*;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.server.ResponseStatusException;

/** The statements {@link DatabaseDialect} writes differently for PostgreSQL and H2. */
abstract class DialectStatementCases {
    static final String ADMIN = "dialect@example.test";
    static final String PASSWORD = "DialectPassword123!";
    static final String SERVICE_KEY = "dialect-service-key-at-least-32-characters";

    @Autowired AuthService auth;
    @Autowired MemberSecrets secrets;
    @Autowired TransportRecordController transport;
    @Autowired ObjectMapper json;

    @Test
    void writingAgainReplacesASecretAndAStaleTransportWriteLoses() {
        String bearer = "Bearer " + auth.login(ADMIN, PASSWORD).token();
        secrets.write(bearer, "DIALECT_REF", "first");
        secrets.write(bearer, "DIALECT_REF", "second");
        assertEquals("second", secrets.read(bearer, "DIALECT_REF"));

        var grant =
                json.valueToTree(Map.of("kind", "grant", "payload", Map.of("token", "fixture")));
        assertEquals(0, transport.read(SERVICE_KEY).getBody().revision());
        var first = new TransportRecordController.Update(0, grant);
        assertEquals(1, transport.write(SERVICE_KEY, first).getBody().revision());
        assertEquals(
                409,
                assertThrows(
                                ResponseStatusException.class,
                                () -> transport.write(SERVICE_KEY, first))
                        .getStatusCode()
                        .value());
        assertEquals(grant, transport.read(SERVICE_KEY).getBody().record());
    }
}
