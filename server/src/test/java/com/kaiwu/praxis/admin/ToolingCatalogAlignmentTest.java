package com.kaiwu.praxis.admin;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.web.server.ResponseStatusException;

/**
 * Verifies M10 plugin catalog alignment, retired/core upload rejection, and legacy seed pruning
 * against the local H2 PostgreSQL-mode development database.
 */
@SpringBootTest(
        properties = {
            "spring.datasource.url=jdbc:h2:mem:tooling_alignment;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1",
            "workdsh.bootstrap.admin-email=align@example.test",
            "workdsh.bootstrap.admin-password=AlignPassword123!",
            "workdsh.secrets.encryption-key=AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=",
            "workdsh.license.enforced=false"
        })
class ToolingCatalogAlignmentTest {
    @Autowired ToolingController controller;
    @Autowired AuthService auth;
    @Autowired JdbcTemplate db;

    private String adminBearer() {
        return "Bearer " + auth.login("align@example.test", "AlignPassword123!").token();
    }

    private String createMemberBearer(String org) {
        String id = UUID.randomUUID().toString();
        db.update(
                "insert into members(id,organization_id,email,display_name,role,password_hash,must_change_password,active,revision) values(?,?,?,?,?,?,false,true,1)",
                id,
                org,
                id + "@example.test",
                "Member",
                "MEMBER",
                auth.encode("MemberPassword123!"));
        db.update(
                "insert into member_profiles(member_id,organization_id,department_id,username,employee_number,job_title) values(?,?,null,?,?,?)",
                id,
                org,
                "user-" + id,
                "",
                "");
        return "Bearer " + auth.login(id + "@example.test", "MemberPassword123!").token();
    }

    @Test
    void seedsM10OptionalCatalogRejectsRetiredAndCoreUploadsAndPrunesLegacyRows() throws Exception {
        String bearer = adminBearer();
        String org = auth.actor(bearer).organizationId();

        // 1. Fresh seed has exactly 14 optional bundles: 4 default-enabled, 10 default-disabled.
        var catalog = controller.readPlugins(bearer).getBody();
        assertEquals(14, catalog.plugins().size());
        var enabledIds =
                catalog.plugins().stream()
                        .filter(ToolingCatalog.Plugin::enabled)
                        .map(ToolingCatalog.Plugin::id)
                        .toList();
        assertEquals(
                List.of(
                        "dsh-better-sidebar",
                        "dsh-mnemon",
                        "dsh-context",
                        "dsh-session-cleaner"),
                enabledIds);

        // 2. Member receives only the 4 default-enabled optional bundles by default.
        String memberBearer = createMemberBearer(org);
        var pulled = controller.memberTooling(memberBearer).getBody();
        assertEquals(4, pulled.plugins().size());

        // 3. Uploads of retired or core-mandatory packages are refused with HTTP 400.
        for (String blocked :
                List.of(
                        "dsh-mineru",
                        "dsh-vision-plugin",
                        "dsh-ui-appearance",
                        "dsh-playwright-browser",
                        "workdsh-plugin-library",
                        "workdsh-plugin-knowledge",
                        "workdsh-plugin-assets",
                        "@deepseek-ai/dsh-base")) {
            byte[] tgz = ToolingDistributionTest.pluginArchive(blocked, "1.0.0", true);
            var err =
                    assertThrows(
                            ResponseStatusException.class,
                            () ->
                                    controller.uploadPlugin(
                                            bearer,
                                            new MockMultipartFile(
                                                    "file",
                                                    "pkg.tgz",
                                                    "application/gzip",
                                                    tgz),
                                            null));
            assertEquals(400, err.getStatusCode().value(), "expected 400 for " + blocked);
        }

        // 4. Both "http" and "streamable-http" MCP transports are accepted.
        long mcpRev = controller.readMcp(bearer).getBody().revision();
        var savedMcp =
                controller
                        .updateMcp(
                                bearer,
                                new ToolingCatalog.McpUpdate(
                                        mcpRev,
                                        List.of(
                                                new ToolingCatalog.McpServer(
                                                        "corp-http",
                                                        "Corp HTTP",
                                                        "http",
                                                        null,
                                                        List.of(),
                                                        "https://mcp.example.test/http",
                                                        List.of(),
                                                        List.of(),
                                                        true),
                                                new ToolingCatalog.McpServer(
                                                        "corp-stream",
                                                        "Corp Stream",
                                                        "streamable-http",
                                                        null,
                                                        List.of(),
                                                        "https://mcp.example.test/stream",
                                                        List.of(),
                                                        List.of(),
                                                        true))))
                        .getBody();
        assertEquals(2, savedMcp.mcps().size());

        // 5. Legacy pre-M10 catalog rows containing retired/core entries are auto-pruned on read.
        long revBefore = catalog.revision();
        String legacyJson =
                """
                [
                  {"id":"dsh-mineru","displayName":"MinerU","description":"","source":"bundled","packageName":"dsh-mineru","version":"0.1.15","sha256":null,"enabled":true},
                  {"id":"workdsh-plugin-library","displayName":"资料库","description":"","source":"bundled","packageName":"workdsh-plugin-library","version":"0.1.0","sha256":null,"enabled":true},
                  {"id":"workdsh-plugin-official-writing","displayName":"公文写作","description":"","source":"bundled","packageName":"workdsh-plugin-official-writing","version":"0.1.0","sha256":null,"enabled":true},
                  {"id":"dsh-better-sidebar","displayName":"增强右侧栏","description":"","source":"bundled","packageName":"dsh-better-sidebar","version":"0.28.0","sha256":null,"enabled":true},
                  {"id":"acme-custom","displayName":"自定义","description":"","source":"uploaded","packageName":"acme-custom","version":"1.0.0","sha256":"aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa","enabled":true}
                ]
                """;
        db.update(
                "update organization_tooling_plugins set revision=?,plugins_json=? where organization_id=?",
                revBefore + 1,
                legacyJson,
                org);

        var reconciled = controller.readPlugins(bearer).getBody();
        assertEquals(revBefore + 2, reconciled.revision());
        var ids = reconciled.plugins().stream().map(ToolingCatalog.Plugin::id).toList();
        assertEquals(List.of("dsh-better-sidebar", "acme-custom"), ids);
        assertFalse(ids.contains("dsh-mineru"));
        assertTrue(ids.contains("acme-custom"));
    }
}
