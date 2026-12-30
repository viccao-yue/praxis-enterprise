package com.kaiwu.praxis.admin;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.server.ResponseStatusException;

/**
 * The catalog is organization-wide and the cases share one database, so each case replaces the
 * catalog it needs and uses its own departments and members.
 */
@PostgresBacked
@SpringBootTest(
        properties = {
            "workdsh.bootstrap.admin-email=tooling@example.test",
            "workdsh.bootstrap.admin-password=ToolingPassword123!",
            "workdsh.secrets.encryption-key=AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=",
            "workdsh.license.enforced=false"
        })
class ToolingDistributionTest {
    static final String ADMIN = "tooling@example.test";
    static final String ADMIN_PASSWORD = "ToolingPassword123!";
    static final String MEMBER_PASSWORD = "MemberPassword123!";

    @Autowired ToolingCatalog tooling;
    @Autowired ToolingController controller;
    @Autowired OrganizationController organization;
    @Autowired AuthService auth;
    @Autowired JdbcTemplate db;

    String adminBearer() {
        return "Bearer " + auth.login(ADMIN, ADMIN_PASSWORD).token();
    }

    String org(String bearer) {
        return auth.actor(bearer).organizationId();
    }

    String department(String org, String parentId, String name) {
        String id = UUID.randomUUID().toString();
        db.update(
                "insert into departments(id,organization_id,parent_id,name,revision) values(?,?,?,?,1)",
                id,
                org,
                parentId,
                name);
        return id;
    }

    String member(String org, String departmentId) {
        String id = UUID.randomUUID().toString();
        db.update(
                "insert into members(id,organization_id,email,display_name,role,password_hash,must_change_password,active,revision) values(?,?,?,?,?,?,false,true,1)",
                id,
                org,
                id + "@example.test",
                "Member",
                "MEMBER",
                auth.encode(MEMBER_PASSWORD));
        db.update(
                "insert into member_profiles(member_id,organization_id,department_id,username,employee_number,job_title) values(?,?,?,?,?,?)",
                id,
                org,
                departmentId,
                "user-" + id,
                "",
                "");
        return id;
    }

    String memberBearer(String memberId) {
        return "Bearer " + auth.login(memberId + "@example.test", MEMBER_PASSWORD).token();
    }

    static ToolingCatalog.SecretField secret(String name, String value) {
        return new ToolingCatalog.SecretField(name, false, value);
    }

    /** Blank value with hasValue=true is what the console sends to keep a stored secret. */
    static ToolingCatalog.SecretField keep(String name) {
        return new ToolingCatalog.SecretField(name, true, "");
    }

    static ToolingCatalog.McpServer httpMcp(
            String id, boolean enabled, ToolingCatalog.SecretField... headers) {
        return new ToolingCatalog.McpServer(
                id,
                "MCP " + id,
                "http",
                null,
                List.of(),
                "https://mcp.example.test/v1",
                List.of(headers),
                List.of(),
                enabled);
    }

    static ToolingCatalog.Skill skill(String id, boolean enabled) {
        return new ToolingCatalog.Skill(id, "Skill " + id, "markdown", "# " + id, enabled);
    }

    ToolingCatalog.McpCatalog replaceMcps(String bearer, ToolingCatalog.McpServer... mcps) {
        long revision = controller.readMcp(bearer).getBody().revision();
        return controller
                .updateMcp(bearer, new ToolingCatalog.McpUpdate(revision, List.of(mcps)))
                .getBody();
    }

    ToolingCatalog.SkillCatalog replaceSkills(String bearer, ToolingCatalog.Skill... skills) {
        long revision = controller.readSkills(bearer).getBody().revision();
        return controller
                .updateSkills(bearer, new ToolingCatalog.SkillUpdate(revision, List.of(skills)))
                .getBody();
    }

    ToolingCatalog.Assignment override(
            String bearer,
            String scopeType,
            String scopeId,
            Map<String, Boolean> mcp,
            Map<String, Boolean> skill) {
        long revision = controller.readAssignment(bearer, scopeType, scopeId).getBody().revision();
        return controller
                .updateAssignment(
                        bearer,
                        scopeType,
                        scopeId,
                        new ToolingCatalog.AssignmentUpdate(revision, mcp, skill))
                .getBody();
    }

    static void assertStatus(int expected, Executable call) {
        assertEquals(
                expected,
                assertThrows(ResponseStatusException.class, call).getStatusCode().value());
    }

    @Test
    void catalogsHaveIndependentRevisionsAndSecretsStayEncrypted() {
        String bearer = adminBearer();
        var admin = auth.actor(bearer);
        String org = admin.organizationId();
        long mcpBefore = controller.readMcp(bearer).getBody().revision();
        long skillBefore = controller.readSkills(bearer).getBody().revision();

        var mcp =
                new ToolingCatalog.McpServer(
                        "remote",
                        "Remote MCP",
                        "http",
                        null,
                        List.of(),
                        "https://mcp.example.test/v1",
                        List.of(secret("Authorization", "Bearer secret-header")),
                        List.of(secret("TOKEN", "super-secret-token")),
                        true);
        var savedMcp =
                controller
                        .updateMcp(bearer, new ToolingCatalog.McpUpdate(mcpBefore, List.of(mcp)))
                        .getBody();
        assertEquals(mcpBefore + 1, savedMcp.revision());
        assertEquals(skillBefore, controller.readSkills(bearer).getBody().revision());
        assertTrue(savedMcp.mcps().get(0).headers().get(0).hasValue());
        assertNull(savedMcp.mcps().get(0).headers().get(0).value());
        assertNull(savedMcp.mcps().get(0).env().get(0).value());
        assertEquals(
                "Bearer secret-header", tooling.revealHeader(admin, "remote", "Authorization"));
        assertEquals("super-secret-token", tooling.revealEnv(admin, "remote", "TOKEN"));
        String stored =
                db.queryForObject(
                        "select mcps_json from organization_tooling_mcp where organization_id=?",
                        String.class,
                        org);
        assertFalse(stored.contains("secret-header"));
        assertFalse(stored.contains("super-secret-token"));

        var savedSkill =
                controller
                        .updateSkills(
                                bearer,
                                new ToolingCatalog.SkillUpdate(
                                        skillBefore, List.of(skill("code-review", true))))
                        .getBody();
        assertEquals(skillBefore + 1, savedSkill.revision());
        assertEquals(mcpBefore + 1, controller.readMcp(bearer).getBody().revision());

        String memberBearer = memberBearer(member(org, null));
        var pulled = controller.memberTooling(memberBearer).getBody();
        assertEquals("Bearer secret-header", pulled.mcps().get(0).headers().get(0).value());
        assertEquals("super-secret-token", pulled.mcps().get(0).env().get(0).value());
        assertEquals(mcpBefore + 1, pulled.mcpRevision());
        assertEquals(skillBefore + 1, pulled.skillRevision());

        assertStatus(403, () -> tooling.readMcp(auth.actor(memberBearer)));
        assertStatus(
                409,
                () ->
                        controller.updateMcp(
                                bearer, new ToolingCatalog.McpUpdate(mcpBefore, List.of(mcp))));
    }

    @Test
    void overridesAndRevealsAreAuditedWithinTheTargetColumn() {
        String bearer = adminBearer();
        String org = org(bearer);
        // Longest ids the API accepts: the audit target column is varchar(64).
        String longestMcpId = "m" + "x".repeat(63);
        String longestHeader = "X-" + "a".repeat(62);
        replaceMcps(bearer, httpMcp(longestMcpId, true, secret(longestHeader, "long-name-secret")));
        assertStatus(400, () -> replaceMcps(bearer, httpMcp(longestMcpId + "x", true)));

        String departmentId = department(org, null, "Audit");
        String memberId = member(org, departmentId);
        assertEquals(
                1,
                override(bearer, "DEPARTMENT", departmentId, Map.of(longestMcpId, false), null)
                        .revision());
        assertEquals(
                1,
                override(bearer, "MEMBER", memberId, Map.of(longestMcpId, true), null).revision());
        assertEquals(
                "long-name-secret",
                controller
                        .revealHeader(bearer, longestMcpId, longestHeader)
                        .getBody()
                        .get("value"));

        List<String> targets =
                db.queryForList(
                        "select target_id from audit_events where organization_id=? and action like 'organization.tooling.%'",
                        String.class, org);
        assertTrue(
                targets.containsAll(List.of(departmentId, memberId, longestMcpId)),
                targets.toString());
        assertTrue(targets.stream().allMatch(target -> target.length() <= 64), targets.toString());
    }

    @Test
    void deliveredItemsAreMarkedEnabledEvenWhenTheOrganizationDefaultIsOff() {
        String bearer = adminBearer();
        String org = org(bearer);
        replaceMcps(bearer, httpMcp("default-off", false));
        replaceSkills(bearer, skill("default-off", false));
        String forced = member(org, null);
        String untouched = member(org, null);
        override(
                bearer, "MEMBER", forced, Map.of("default-off", true), Map.of("default-off", true));

        var delivered = controller.memberTooling(memberBearer(forced)).getBody();
        assertEquals(
                List.of(true),
                delivered.mcps().stream().map(ToolingCatalog.McpServer::enabled).toList());
        assertEquals(
                List.of(true),
                delivered.skills().stream().map(ToolingCatalog.Skill::enabled).toList());

        var nothing = controller.memberTooling(memberBearer(untouched)).getBody();
        assertTrue(nothing.mcps().isEmpty());
        assertTrue(nothing.skills().isEmpty());
    }

    @Test
    void departmentOverridesApplyToSubDepartmentsAndTheNearestWins() {
        String bearer = adminBearer();
        String org = org(bearer);
        replaceMcps(bearer, httpMcp("remote", true));
        replaceSkills(bearer, skill("code-review", true));
        String root = department(org, null, "RnD");
        String middle = department(org, root, "Platform");
        String leaf = department(org, middle, "Backend");
        String inRoot = memberBearer(member(org, root));
        String leafMember = member(org, leaf);
        String inLeaf = memberBearer(leafMember);

        override(bearer, "DEPARTMENT", root, Map.of("remote", false), Map.of("code-review", false));
        assertTrue(controller.memberTooling(inRoot).getBody().mcps().isEmpty());
        var inherited = controller.memberTooling(inLeaf).getBody();
        assertTrue(
                inherited.mcps().isEmpty(),
                "an ancestor department's override reaches sub-departments");
        assertTrue(inherited.skills().isEmpty());

        override(bearer, "DEPARTMENT", middle, Map.of("remote", true), null);
        var nearest = controller.memberTooling(inLeaf).getBody();
        assertEquals(1, nearest.mcps().size(), "the nearer department wins over the root");
        assertTrue(
                nearest.skills().isEmpty(),
                "ids the nearer department does not mention still inherit");
        assertEquals(2, nearest.departmentAssignmentRevision());
        assertTrue(controller.memberTooling(inRoot).getBody().mcps().isEmpty());

        override(
                bearer, "MEMBER", leafMember, Map.of("remote", false), Map.of("code-review", true));
        var personal = controller.memberTooling(inLeaf).getBody();
        assertTrue(personal.mcps().isEmpty(), "the member override wins over every department");
        assertEquals(1, personal.skills().size());
    }

    @Test
    void clearingAnOverrideKeepsItsRevisionMovingForward() {
        String bearer = adminBearer();
        String org = org(bearer);
        replaceMcps(bearer, httpMcp("remote", true));
        String memberId = member(org, null);

        var first = override(bearer, "MEMBER", memberId, Map.of("remote", false), null);
        assertEquals(1, first.revision());
        var cleared =
                controller
                        .updateAssignment(
                                bearer,
                                "MEMBER",
                                memberId,
                                new ToolingCatalog.AssignmentUpdate(1, Map.of(), Map.of()))
                        .getBody();
        assertEquals(2, cleared.revision());
        assertTrue(cleared.mcp().isEmpty());
        assertTrue(
                controller.listAssignments(bearer).getBody().stream()
                        .noneMatch(item -> item.scopeId().equals(memberId)),
                "a cleared override is not listed as a rule");
        assertEquals(1, controller.memberTooling(memberBearer(memberId)).getBody().mcps().size());

        assertStatus(
                409,
                () ->
                        controller.updateAssignment(
                                bearer,
                                "MEMBER",
                                memberId,
                                new ToolingCatalog.AssignmentUpdate(
                                        1, Map.of("remote", false), null)));
        assertStatus(
                409,
                () ->
                        controller.updateAssignment(
                                bearer,
                                "MEMBER",
                                memberId,
                                new ToolingCatalog.AssignmentUpdate(
                                        0, Map.of("remote", false), null)));
        assertEquals(
                3,
                controller
                        .updateAssignment(
                                bearer,
                                "MEMBER",
                                memberId,
                                new ToolingCatalog.AssignmentUpdate(
                                        2, Map.of("remote", false), null))
                        .getBody()
                        .revision());
    }

    @Test
    void aRenamedMcpOrFieldMustHaveItsSecretEnteredAgain() {
        String bearer = adminBearer();
        var admin = auth.actor(bearer);
        var saved =
                replaceMcps(
                        bearer,
                        httpMcp("first-id", true, secret("Authorization", "Bearer keep-me")));

        // Same id and field name: a blank value keeps the stored secret.
        var kept = replaceMcps(bearer, httpMcp("first-id", true, keep("Authorization")));
        assertEquals(saved.revision() + 1, kept.revision());
        assertEquals("Bearer keep-me", tooling.revealHeader(admin, "first-id", "Authorization"));

        // Renamed id, or renamed field: refused instead of silently saving an empty secret.
        assertStatus(
                400, () -> replaceMcps(bearer, httpMcp("second-id", true, keep("Authorization"))));
        assertStatus(400, () -> replaceMcps(bearer, httpMcp("first-id", true, keep("X-Api-Key"))));
        assertEquals(kept.revision(), controller.readMcp(bearer).getBody().revision());
        assertEquals("Bearer keep-me", tooling.revealHeader(admin, "first-id", "Authorization"));

        replaceMcps(
                bearer,
                httpMcp("second-id", true, secret("Authorization", "Bearer entered-again")));
        assertEquals(
                "Bearer entered-again", tooling.revealHeader(admin, "second-id", "Authorization"));
    }

    @Test
    void deletingACatalogItemDropsItsOverrideSoTheSameIdStartsClean() {
        String bearer = adminBearer();
        String org = org(bearer);
        replaceSkills(bearer, skill("demo", false));
        String memberId = member(org, null);
        override(bearer, "MEMBER", memberId, null, Map.of("demo", true));
        assertEquals(1, controller.memberTooling(memberBearer(memberId)).getBody().skills().size());

        replaceSkills(bearer);
        assertTrue(
                controller.listAssignments(bearer).getBody().stream()
                        .noneMatch(item -> item.scopeId().equals(memberId)));
        assertEquals(
                2,
                db.queryForObject(
                        "select revision from organization_tooling_assignments where scope_id=?",
                        Long.class,
                        memberId));

        replaceSkills(bearer, skill("demo", false));
        assertTrue(controller.memberTooling(memberBearer(memberId)).getBody().skills().isEmpty());
    }

    @Test
    void missingTransportAndEmptyArgumentsAreRejected() {
        String bearer = adminBearer();
        long revision = controller.readMcp(bearer).getBody().revision();
        assertStatus(
                400,
                () ->
                        controller.updateMcp(
                                bearer,
                                new ToolingCatalog.McpUpdate(
                                        revision,
                                        List.of(
                                                new ToolingCatalog.McpServer(
                                                        "demo", "Demo", null, "demo", List.of(),
                                                        null, List.of(), List.of(), false)))));
        var args = new java.util.ArrayList<String>();
        args.add(null);
        assertStatus(
                400,
                () ->
                        controller.updateMcp(
                                bearer,
                                new ToolingCatalog.McpUpdate(
                                        revision,
                                        List.of(
                                                new ToolingCatalog.McpServer(
                                                        "demo", "Demo", "stdio", "demo", args, null,
                                                        List.of(), List.of(), false)))));
        assertEquals(revision, controller.readMcp(bearer).getBody().revision());
    }

    @Test
    void deletingADepartmentRemovesItsOverride() {
        String bearer = adminBearer();
        String org = org(bearer);
        replaceSkills(bearer, skill("code-review", false));
        String departmentId = department(org, null, "Temporary");
        override(bearer, "DEPARTMENT", departmentId, null, Map.of("code-review", true));
        assertTrue(
                controller.listAssignments(bearer).getBody().stream()
                        .anyMatch(item -> item.scopeId().equals(departmentId)));

        organization.delete(bearer, departmentId);

        assertTrue(
                controller.listAssignments(bearer).getBody().stream()
                        .noneMatch(item -> item.scopeId().equals(departmentId)));
        assertEquals(
                0,
                db.queryForObject(
                        "select count(*) from organization_tooling_assignments where scope_id=?",
                        Integer.class,
                        departmentId));
    }

    @Test
    void aConsoleSessionCannotPullDecryptedTooling() {
        String desktop = adminBearer();
        replaceMcps(
                desktop,
                httpMcp("remote", true, secret("Authorization", "Bearer console-must-not-see")));
        // This is the session the console cookie carries (BrowserSessionFilter turns it into a
        // Bearer).
        String console = "Bearer " + auth.login(ADMIN, ADMIN_PASSWORD, "console").token();

        assertStatus(403, () -> controller.memberTooling(console));
        assertEquals(
                "Bearer console-must-not-see",
                controller.memberTooling(desktop).getBody().mcps().get(0).headers().get(0).value());
    }

    @Test
    void fingerprintChangesOnlyWhenTheDeliveredConfigurationChanges() {
        String bearer = adminBearer();
        String org = org(bearer);
        replaceMcps(bearer, httpMcp("remote", true, secret("Authorization", "Bearer one")));
        replaceSkills(bearer, skill("code-review", true));
        String memberId = member(org, null);
        String memberBearer = memberBearer(memberId);
        String original = controller.memberTooling(memberBearer).getBody().fingerprint();
        assertEquals(64, original.length());
        assertEquals(original, controller.memberTooling(memberBearer).getBody().fingerprint());

        // Someone else's override moves revisions elsewhere but not what this member receives.
        override(bearer, "MEMBER", member(org, null), Map.of("remote", false), null);
        assertEquals(original, controller.memberTooling(memberBearer).getBody().fingerprint());

        replaceMcps(bearer, httpMcp("remote", true, secret("Authorization", "Bearer two")));
        String rotated = controller.memberTooling(memberBearer).getBody().fingerprint();
        assertNotEquals(original, rotated);

        override(bearer, "MEMBER", memberId, null, Map.of("code-review", false));
        assertNotEquals(rotated, controller.memberTooling(memberBearer).getBody().fingerprint());
    }

    @Test
    void firstPluginCatalogReadSeedsOptionalBundledPlugins() {
        String bearer = adminBearer();
        String org = org(bearer);
        // Other test methods in this class share the same organization and may upload plugins.
        db.update("delete from organization_tooling_plugins where organization_id=?", org);
        var catalog = controller.readPlugins(bearer).getBody();
        assertTrue(catalog.revision() >= 1);
        assertEquals(14, catalog.plugins().size(), "seed must match M10 14 optionalBundles");
        var byId =
                catalog.plugins().stream()
                        .collect(java.util.stream.Collectors.toMap(ToolingCatalog.Plugin::id, p -> p));
        assertTrue(
                byId.keySet()
                        .containsAll(
                                List.of(
                                        "workdsh-plugin-experts",
                                        "workdsh-plugin-workbenches",
                                        "dsh-better-sidebar",
                                        "dsh-mnemon",
                                        "dsh-context",
                                        "dsh-session-cleaner",
                                        "dsh-comfyui")));
        // Default-enabled vs default-disabled matches composition.json defaultDisabledBundles
        var defaultEnabledIds =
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
                defaultEnabledIds);
        assertFalse(byId.get("workdsh-plugin-experts").enabled());
        assertFalse(byId.get("dsh-comfyui").enabled());
        // Core mandatory and retired packages must stay out of the toggleable catalog.
        assertTrue(
                catalog.plugins().stream()
                        .noneMatch(
                                item ->
                                        List.of(
                                                        "@deepseek-ai/dsh-base",
                                                        "@deepseek-ai/dsh-web-app",
                                                        "workdsh-plugin-assets",
                                                        "workdsh-plugin-connectors",
                                                        "workdsh-plugin-official-writing",
                                                        "workdsh-plugin-projects",
                                                        "workdsh-plugin-skills",
                                                        "workdsh-enterprise-connection",
                                                        "workdsh-provider-identity-enterprise",
                                                        "dsh-mineru",
                                                        "dsh-vision-plugin",
                                                        "dsh-ui-appearance",
                                                        "dsh-playwright-browser",
                                                        "workdsh-plugin-library",
                                                        "workdsh-plugin-knowledge")
                                                .contains(item.packageName())));
        assertEquals(
                catalog.revision(),
                controller.readPlugins(bearer).getBody().revision(),
                "seeding happens once");
        String memberBearer = memberBearer(member(org(bearer), null));
        var delivered = controller.memberTooling(memberBearer).getBody();
        assertEquals(catalog.revision(), delivered.pluginRevision());
        assertEquals(
                4,
                delivered.plugins().size(),
                "only the 4 default-enabled optional bundled plugins are delivered by default");
        assertTrue(delivered.plugins().stream().allMatch(ToolingCatalog.Plugin::enabled));
    }

    @Test
    void pluginUploadValidatesArchiveAndDepartmentMemberOverridesApply() throws Exception {
        String bearer = adminBearer();
        String org = org(bearer);
        controller.readPlugins(bearer);
        assertStatus(
                400,
                () -> upload(bearer, "notes.txt", pluginArchive("demo-plugin", "1.0.0", true)));
        assertStatus(
                400,
                () ->
                        upload(
                                bearer,
                                "missing-bundle.tgz",
                                pluginArchive("demo-plugin", "1.0.0", false)));
        assertStatus(
                400,
                () ->
                        upload(
                                bearer,
                                "connectors.tgz",
                                pluginArchive("workdsh-plugin-connectors", "1.0.0", true)));
        assertStatus(
                400,
                () ->
                        upload(
                                bearer,
                                "assets.tgz",
                                pluginArchive("workdsh-plugin-assets", "1.0.0", true)));
        assertStatus(
                400,
                () ->
                        upload(
                                bearer,
                                "retired-mineru.tgz",
                                pluginArchive("dsh-mineru", "0.1.15", true)));
        assertStatus(
                400,
                () ->
                        upload(
                                bearer,
                                "retired-library.tgz",
                                pluginArchive("workdsh-plugin-library", "0.1.0", true)));
        assertStatus(400, () -> upload(bearer, "plain.tgz", "not-a-gzip".getBytes()));

        var uploaded =
                upload(bearer, "demo-plugin.tgz", pluginArchive("demo-plugin", "1.2.3", true))
                        .getBody();
        var demo =
                uploaded.plugins().stream()
                        .filter(item -> item.id().equals("demo-plugin"))
                        .findFirst()
                        .orElseThrow();
        assertEquals("uploaded", demo.source());
        assertEquals("1.2.3", demo.version());
        assertEquals(64, demo.sha256().length());
        byte[] stored = controller.downloadPluginArchive(bearer, "demo-plugin").getBody();
        assertEquals(demo.sha256(), PluginArchives.sha256(stored));

        String root = department(org, null, "PluginRoot");
        String leaf = department(org, root, "PluginLeaf");
        String allowed = member(org, leaf);
        String denied = member(org, null);
        overridePlugin(bearer, "DEPARTMENT", root, Map.of("demo-plugin", false));
        overridePlugin(
                bearer,
                "MEMBER",
                allowed,
                Map.of(
                        "demo-plugin", true,
                        "dsh-better-sidebar", false,
                        "workdsh-plugin-experts", true));

        var allowedPull = controller.memberTooling(memberBearer(allowed)).getBody();
        assertTrue(
                allowedPull.plugins().stream().anyMatch(item -> item.id().equals("demo-plugin")));
        assertTrue(
                allowedPull.plugins().stream()
                        .anyMatch(item -> item.id().equals("workdsh-plugin-experts")));
        assertTrue(
                allowedPull.plugins().stream()
                        .noneMatch(item -> item.id().equals("dsh-better-sidebar")));
        assertEquals(
                stored.length,
                controller
                        .downloadMemberPluginArchive(memberBearer(allowed), "demo-plugin")
                        .getBody()
                        .length);

        var deniedPull = controller.memberTooling(memberBearer(denied)).getBody();
        assertTrue(deniedPull.plugins().stream().anyMatch(item -> item.id().equals("demo-plugin")));
        overridePlugin(bearer, "MEMBER", denied, Map.of("demo-plugin", false));
        assertStatus(
                403,
                () -> controller.downloadMemberPluginArchive(memberBearer(denied), "demo-plugin"));
    }

    @Test
    void legacySeededRetiredAndCorePluginsAreAutoPrunedOnRead() throws Exception {
        String bearer = adminBearer();
        String org = org(bearer);
        controller.readPlugins(bearer);
        long revBefore =
                db.queryForObject(
                        "select revision from organization_tooling_plugins where organization_id=?",
                        Long.class,
                        org);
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

        var catalog = controller.readPlugins(bearer).getBody();
        assertEquals(revBefore + 2, catalog.revision());
        var ids = catalog.plugins().stream().map(ToolingCatalog.Plugin::id).toList();
        assertEquals(List.of("dsh-better-sidebar", "acme-custom"), ids);

        // Restore clean seed for any subsequent tests sharing the organization row.
        db.update("delete from organization_tooling_plugins where organization_id=?", org);
    }

    @Test
    void consoleSessionCannotDownloadMemberPluginArchive() throws Exception {
        String desktop = adminBearer();
        upload(desktop, "demo-plugin.tgz", pluginArchive("console-plugin", "0.0.1", true));
        String console = "Bearer " + auth.login(ADMIN, ADMIN_PASSWORD, "console").token();
        assertStatus(403, () -> controller.memberTooling(console));
        assertStatus(403, () -> controller.downloadMemberPluginArchive(console, "console-plugin"));
        String memberBearer = memberBearer(member(org(desktop), null));
        assertEquals(
                200,
                controller
                        .downloadMemberPluginArchive(memberBearer, "console-plugin")
                        .getStatusCode()
                        .value());
    }

    org.springframework.http.ResponseEntity<ToolingCatalog.PluginCatalog> upload(
            String bearer, String filename, byte[] bytes) throws Exception {
        return controller.uploadPlugin(
                bearer,
                new org.springframework.mock.web.MockMultipartFile(
                        "file", filename, "application/gzip", bytes),
                null);
    }

    ToolingCatalog.Assignment overridePlugin(
            String bearer, String scopeType, String scopeId, Map<String, Boolean> plugin) {
        long revision = controller.readAssignment(bearer, scopeType, scopeId).getBody().revision();
        return controller
                .updateAssignment(
                        bearer,
                        scopeType,
                        scopeId,
                        new ToolingCatalog.AssignmentUpdate(revision, null, null, plugin))
                .getBody();
    }

    static byte[] pluginArchive(String name, String version, boolean bundle) throws Exception {
        String manifest =
                bundle
                        ? "{\"name\":\""
                                + name
                                + "\",\"version\":\""
                                + version
                                + "\",\"dsh\":{\"bundle\":{\"patch\":\"./cordis.patch.yml\"}}}"
                        : "{\"name\":\"" + name + "\",\"version\":\"" + version + "\"}";
        var tar = new java.io.ByteArrayOutputStream();
        writeTarFile(
                tar,
                "package/package.json",
                manifest.getBytes(java.nio.charset.StandardCharsets.UTF_8));
        tar.write(new byte[1024]);
        var gzip = new java.io.ByteArrayOutputStream();
        try (var out = new java.util.zip.GZIPOutputStream(gzip)) {
            out.write(tar.toByteArray());
        }
        return gzip.toByteArray();
    }

    static void writeTarFile(java.io.OutputStream out, String name, byte[] body) throws Exception {
        byte[] header = new byte[512];
        byte[] nameBytes = name.getBytes(java.nio.charset.StandardCharsets.US_ASCII);
        System.arraycopy(nameBytes, 0, header, 0, nameBytes.length);
        String size = String.format("%011o", body.length);
        System.arraycopy(
                size.getBytes(java.nio.charset.StandardCharsets.US_ASCII), 0, header, 124, 11);
        header[156] = '0';
        System.arraycopy(
                "ustar".getBytes(java.nio.charset.StandardCharsets.US_ASCII), 0, header, 257, 5);
        int checksum = 0;
        for (int i = 0; i < 512; i++) checksum += (i >= 148 && i < 156) ? 32 : header[i] & 0xff;
        String sum = String.format("%06o", checksum);
        System.arraycopy(
                sum.getBytes(java.nio.charset.StandardCharsets.US_ASCII), 0, header, 148, 6);
        header[154] = 0;
        header[155] = ' ';
        out.write(header);
        out.write(body);
        int pad = (512 - (body.length % 512)) % 512;
        if (pad > 0) out.write(new byte[pad]);
    }
}
