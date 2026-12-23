package com.kaiwu.praxis.admin;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

@PostgresBacked
@SpringBootTest(
        properties = {
            "workdsh.bootstrap.admin-email=audit-owner@example.test",
            "workdsh.bootstrap.admin-password=AuditRecordPassword123!"
        })
@AutoConfigureMockMvc
class AuditRecordTest {
    static final String PASSWORD = "AuditRecordPassword123!";

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired JdbcTemplate db;
    @Autowired AuthService auth;

    JsonNode call(MockHttpServletRequestBuilder request, String token, Object body, int expected)
            throws Exception {
        if (token != null) request.header("Authorization", "Bearer " + token);
        if (body != null)
            request.contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body));
        var response = mvc.perform(request).andReturn().getResponse();
        assertEquals(expected, response.getStatus(), response.getContentAsString());
        String content = response.getContentAsString();
        return content.isBlank() ? json.nullNode() : json.readTree(content);
    }

    String login(String email) throws Exception {
        return call(
                        post("/api/auth/login"),
                        null,
                        Map.of("email", email, "password", PASSWORD),
                        200)
                .path("token")
                .asText();
    }

    @Test
    void administratorsReadTheNewestHundredEventsOfTheirOrganization() throws Exception {
        String owner = login("audit-owner@example.test");
        var actor = auth.actor("Bearer " + owner);
        String org = actor.organizationId();
        String member = UUID.randomUUID().toString();
        db.update(
                "insert into members(id,organization_id,email,display_name,role,password_hash,must_change_password,active,revision) values (?,?,?,?,?,?,false,true,1)",
                member,
                org,
                "audit-member@example.test",
                "Member",
                "MEMBER",
                auth.encode(PASSWORD));
        // 100 older events than the two made below, and a newer one of another organization.
        String insert =
                "insert into audit_events(id,organization_id,actor_id,action,target_id,occurred_at) values (?,?,?,?,?,?)";
        var past = Instant.now().minusSeconds(3600);
        for (int i = 0; i < 100; i++)
            db.update(
                    insert,
                    UUID.randomUUID().toString(),
                    org,
                    actor.id(),
                    "fixture.older",
                    null,
                    Timestamp.from(past.minusSeconds(i)));
        db.update(
                insert,
                UUID.randomUUID().toString(),
                "another-organization",
                actor.id(),
                "fixture.foreign",
                null,
                Timestamp.from(Instant.now().plusSeconds(3600)));

        call(patch("/api/admin/organization"), owner, Map.of("name", "Audited"), 200);
        String department =
                call(
                                post("/api/admin/organization/departments"),
                                owner,
                                Map.of("name", "Finance", "parentId", "", "expectedRevision", 0),
                                200)
                        .path("id")
                        .asText();

        var events = call(get("/api/admin/audit"), owner, null, 200);
        assertEquals(100, events.size());
        assertEquals("department.created", events.get(0).path("action").asText());
        assertEquals(department, events.get(0).path("targetId").asText());
        assertEquals(actor.id(), events.get(0).path("actorId").asText());
        assertFalse(events.get(0).path("id").asText().isBlank());
        assertTrue(events.get(0).hasNonNull("occurredAt"));
        assertEquals("organization.renamed", events.get(1).path("action").asText());
        assertEquals(org, events.get(1).path("targetId").asText());
        for (int i = 2; i < 100; i++)
            assertEquals("fixture.older", events.get(i).path("action").asText());

        call(get("/api/admin/audit"), login("audit-member@example.test"), null, 403);
        call(get("/api/admin/audit"), null, null, 401);
    }
}
