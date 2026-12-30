package com.kaiwu.praxis.admin;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.kaiwu.praxis.admin.license.LicenseService;
import java.net.URI;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
public class ToolingCatalog {
    public record SecretField(String name, boolean hasValue, String value) {}

    public record McpServer(
            String id,
            String displayName,
            String transport,
            String command,
            List<String> args,
            String url,
            List<SecretField> headers,
            List<SecretField> env,
            boolean enabled) {}

    public record Skill(String id, String displayName, String kind, String body, boolean enabled) {}

    public record Plugin(
            String id,
            String displayName,
            String description,
            String source,
            String packageName,
            String version,
            String sha256,
            boolean enabled) {}

    public record McpCatalog(long revision, List<McpServer> mcps) {}

    public record SkillCatalog(long revision, List<Skill> skills) {}

    public record PluginCatalog(long revision, List<Plugin> plugins) {}

    public record McpUpdate(long expectedRevision, List<McpServer> mcps) {}

    public record SkillUpdate(long expectedRevision, List<Skill> skills) {}

    public record PluginUpdate(long expectedRevision, List<Plugin> plugins) {}

    public record PluginArchive(String pluginId, String sha256, long sizeBytes, byte[] bytes) {}

    public record Assignment(
            String scopeType,
            String scopeId,
            long revision,
            Map<String, Boolean> mcp,
            Map<String, Boolean> skill,
            Map<String, Boolean> plugin) {}

    /** Null mcp/skill/plugin means leave that side unchanged; empty map clears that side. */
    public record AssignmentUpdate(
            long expectedRevision,
            Map<String, Boolean> mcp,
            Map<String, Boolean> skill,
            Map<String, Boolean> plugin) {
        public AssignmentUpdate(
                long expectedRevision, Map<String, Boolean> mcp, Map<String, Boolean> skill) {
            this(expectedRevision, mcp, skill, null);
        }
    }

    /**
     * {@code fingerprint} changes exactly when the delivered mcps/skills/plugins change; it is the
     * value a desktop should compare. The revisions are informational: {@code
     * departmentAssignmentRevision} is the sum over the member's department chain and can repeat
     * after a department move.
     */
    public record Effective(
            long mcpRevision,
            long skillRevision,
            long pluginRevision,
            long departmentAssignmentRevision,
            long memberAssignmentRevision,
            String fingerprint,
            List<McpServer> mcps,
            List<Skill> skills,
            List<Plugin> plugins) {}

    private record Delivered(List<McpServer> mcps, List<Skill> skills, List<Plugin> plugins) {}

    private record StoredMcp(long revision, List<McpServer> mcps) {}

    private record StoredSkill(long revision, List<Skill> skills) {}

    private record StoredPlugin(long revision, List<Plugin> plugins) {}

    private record StoredAssignment(
            long revision,
            Map<String, Boolean> mcp,
            Map<String, Boolean> skill,
            Map<String, Boolean> plugin) {}

    private final JdbcTemplate db;
    private final AuthService auth;
    private final MemberSecrets secrets;
    private final ObjectMapper json;
    private final AuditLog audit;
    private final LicenseService licenses;

    private record BundledSeed(
            String id,
            String displayName,
            String description,
            String packageName,
            String version,
            boolean defaultEnabled) {}

    /**
     * Core official, mandatory product, and enterprise runtime packages that cannot be toggled off
     * or overwritten via the organization plugin catalog (aligned with praxis-neo
     * profiles/shared/composition.json).
     */
    private static final Set<String> RESERVED_PACKAGES =
            Set.of(
                    "@deepseek-ai/dsh-base",
                    "@deepseek-ai/dsh-web-app",
                    "workdsh-plugin-assets",
                    "workdsh-plugin-connectors",
                    "workdsh-plugin-official-writing",
                    "workdsh-plugin-projects",
                    "workdsh-plugin-skills",
                    "workdsh-enterprise-connection",
                    "workdsh-provider-identity-enterprise",
                    "workdsh-plugin-enterprise-collaboration",
                    "workdsh-provider-identity-local");

    /**
     * Previously shipped packages removed in M7/M9/M10; blocked from upload and auto-pruned from
     * legacy catalog rows.
     */
    private static final Set<String> RETIRED_PACKAGES =
            Set.of(
                    "@deepseek-ai/dsh-experimental-auto-review",
                    "dsh-ui-appearance",
                    "dsh-playwright-browser",
                    "dsh-mineru",
                    "dsh-vision-plugin",
                    "dsh-drawai",
                    "workdsh-plugin-library",
                    "workdsh-plugin-knowledge");

    /**
     * Optional desktop Profile packages aligned 1:1 with praxis-neo
     * profiles/shared/composition.json (`optionalBundles` and `defaultDisabledBundles`).
     */
    private static final List<BundledSeed> BUNDLED_PLUGIN_SEED =
            List.of(
                    new BundledSeed(
                            "workdsh-plugin-experts",
                            "数字员工与编队",
                            "自定义数字员工角色、方法论、召唤入口与多智能体编队协同。",
                            "workdsh-plugin-experts",
                            "0.1.0-alpha.9",
                            false),
                    new BundledSeed(
                            "workdsh-plugin-workbenches",
                            "应用工作台框架",
                            "用于开发、离线导入与运行定制业务工作台的平台底座。",
                            "workdsh-plugin-workbenches",
                            "3.0.0-alpha.49",
                            false),
                    new BundledSeed(
                            "cocofhu-skillhub",
                            "SkillHub 在线技能广场",
                            "在对话中联网搜索、安装与管理 SkillHub 社区技能。",
                            "@cocofhu/skillhub",
                            "0.2.16",
                            false),
                    new BundledSeed(
                            "dshmarket",
                            "DSH 社区插件市场",
                            "可视化浏览、搜索并一键安装社区第三方 DSH 插件。",
                            "dshmarket",
                            "1.66.8",
                            false),
                    new BundledSeed(
                            "dsh-better-sidebar",
                            "增强右侧栏",
                            "按会话独立展示工作区文件树、文档预览与代码编辑侧栏。",
                            "dsh-better-sidebar",
                            "0.28.0",
                            true),
                    new BundledSeed(
                            "xmanrui-dsh-im",
                            "IM 机器人接入",
                            "将企微、飞书、钉钉、微信、QQ 等 IM 及邮件接入工作台。",
                            "@xmanrui/dsh-im",
                            "5.4.0",
                            false),
                    new BundledSeed(
                            "dsh-mnemon",
                            "长期记忆系统",
                            "跨会话分层记忆与自动回忆，支持在设置中微调策略。",
                            "dsh-mnemon",
                            "0.5.47",
                            true),
                    new BundledSeed(
                            "dsh-remotion",
                            "Remotion 视频生成",
                            "基于 React 编排与渲染演示视频的创作技能。",
                            "dsh-remotion",
                            "0.7.0",
                            false),
                    new BundledSeed(
                            "dsh-comfyui",
                            "ComfyUI 图像工作流",
                            "驱动本地或远端 ComfyUI 服务生成图片与管理工作流。",
                            "dsh-comfyui",
                            "0.5.5",
                            false),
                    new BundledSeed(
                            "bittersmilezzz-dsh-asr-voice",
                            "语音输入与语音对话",
                            "在输入框提供麦克风语音转写与实时语音对话能力。",
                            "@bittersmilezzz/dsh-asr-voice",
                            "0.4.7",
                            false),
                    new BundledSeed(
                            "dsh-free-search",
                            "联网多引擎搜索",
                            "接入 Bing、DuckDuckGo、Baidu、SearXNG 等联网搜索引擎。",
                            "dsh-free-search",
                            "0.9.31",
                            false),
                    new BundledSeed(
                            "dsh-context",
                            "上下文消耗洞察",
                            "查看每轮上下文 Token 构成与演化曲线。",
                            "dsh-context",
                            "0.85.1",
                            true),
                    new BundledSeed(
                            "dsh-connect-workbuddy",
                            "WorkBuddy 模型桥接",
                            "复用本机登录的 WorkBuddy 客户端模型目录与积分概览。",
                            "dsh-connect-workbuddy",
                            "5.36.1",
                            false),
                    new BundledSeed(
                            "dsh-session-cleaner",
                            "会话回收站",
                            "支持将历史会话与子代理树原子移入回收站、搜索恢复或彻底清理。",
                            "dsh-session-cleaner",
                            "0.7.9",
                            true));

    public ToolingCatalog(
            JdbcTemplate db,
            AuthService auth,
            MemberSecrets secrets,
            ObjectMapper json,
            AuditLog audit,
            LicenseService licenses) {
        this.db = db;
        this.auth = auth;
        this.secrets = secrets;
        this.json = json;
        this.audit = audit;
        this.licenses = licenses;
    }

    public McpCatalog readMcp(AuthService.Actor actor) {
        auth.requireReady(actor);
        auth.requireAdmin(actor);
        return maskMcp(storedMcp(actor.organizationId()));
    }

    public SkillCatalog readSkills(AuthService.Actor actor) {
        auth.requireReady(actor);
        auth.requireAdmin(actor);
        StoredSkill stored = storedSkill(actor.organizationId());
        return new SkillCatalog(stored.revision(), stored.skills());
    }

    @Transactional
    public PluginCatalog readPlugins(AuthService.Actor actor) {
        auth.requireReady(actor);
        auth.requireAdmin(actor);
        StoredPlugin stored = storedPlugin(actor.organizationId());
        return new PluginCatalog(stored.revision(), stored.plugins());
    }

    @Transactional
    public McpCatalog updateMcp(AuthService.Actor actor, McpUpdate update) {
        auth.requireReady(actor);
        auth.requireAdmin(actor);
        if (update == null || update.expectedRevision() < 0 || update.mcps() == null)
            bad("Invalid MCP catalog");
        if (update.mcps().size() > 32) bad("Too many MCP entries");
        String org = actor.organizationId();
        db.queryForObject("select id from organizations where id=? for update", String.class, org);
        StoredMcp current = storedMcp(org);
        if (current.revision() != update.expectedRevision())
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT, "MCP catalog changed; refresh before saving");

        Set<String> ids = new HashSet<>();
        List<McpServer> next = new ArrayList<>();
        for (McpServer incoming : update.mcps()) {
            if (incoming == null) bad("Invalid MCP entry");
            McpServer validated = validateMcp(incoming);
            if (!ids.add(validated.id())) bad("Duplicate MCP id");
            McpServer previous =
                    current.mcps().stream()
                            .filter(item -> item.id().equals(validated.id()))
                            .findFirst()
                            .orElse(null);
            next.add(mergeMcpSecrets(org, validated, previous));
        }
        persistMcp(org, current.revision(), next);
        pruneOverrides(org, "mcp", ids);
        audit.record(actor, "organization.tooling.mcp.updated", org);
        return readMcp(actor);
    }

    @Transactional
    public SkillCatalog updateSkills(AuthService.Actor actor, SkillUpdate update) {
        auth.requireReady(actor);
        auth.requireAdmin(actor);
        if (update == null || update.expectedRevision() < 0 || update.skills() == null)
            bad("Invalid Skill catalog");
        if (update.skills().size() > 64) bad("Too many Skill entries");
        String org = actor.organizationId();
        db.queryForObject("select id from organizations where id=? for update", String.class, org);
        StoredSkill current = storedSkill(org);
        if (current.revision() != update.expectedRevision())
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT, "Skill catalog changed; refresh before saving");

        Set<String> ids = new HashSet<>();
        List<Skill> next = new ArrayList<>();
        for (Skill incoming : update.skills()) {
            Skill validated = validateSkill(incoming);
            if (!ids.add(validated.id())) bad("Duplicate Skill id");
            next.add(validated);
        }
        persistSkill(org, current.revision(), next);
        pruneOverrides(org, "skill", ids);
        audit.record(actor, "organization.tooling.skill.updated", org);
        return readSkills(actor);
    }

    @Transactional
    public PluginCatalog updatePlugins(AuthService.Actor actor, PluginUpdate update) {
        auth.requireReady(actor);
        auth.requireAdmin(actor);
        if (update == null || update.expectedRevision() < 0 || update.plugins() == null)
            bad("Invalid plugin catalog");
        if (update.plugins().size() > 128) bad("Too many plugin entries");
        String org = actor.organizationId();
        db.queryForObject("select id from organizations where id=? for update", String.class, org);
        StoredPlugin current = storedPlugin(org);
        if (current.revision() != update.expectedRevision())
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT, "Plugin catalog changed; refresh before saving");

        Map<String, Plugin> previous = new LinkedHashMap<>();
        for (Plugin item : current.plugins()) previous.put(item.id(), item);
        Set<String> ids = new HashSet<>();
        Set<String> bundledKept = new HashSet<>();
        List<Plugin> next = new ArrayList<>();
        for (Plugin incoming : update.plugins()) {
            Plugin validated =
                    validatePluginUpdate(
                            incoming, previous.get(incoming == null ? null : incoming.id()));
            if (!ids.add(validated.id())) bad("Duplicate plugin id");
            if ("bundled".equals(validated.source())) bundledKept.add(validated.id());
            next.add(validated);
        }
        for (Plugin item : current.plugins()) {
            if ("bundled".equals(item.source()) && !bundledKept.contains(item.id()))
                bad("Bundled plugins cannot be removed");
        }
        persistPlugin(org, current.revision(), next);
        pruneOverrides(org, "plugin", ids);
        dropRemovedArchives(org, ids);
        audit.record(actor, "organization.tooling.plugin.updated", org);
        return readPlugins(actor);
    }

    @Transactional
    public PluginCatalog uploadPlugin(
            AuthService.Actor actor, byte[] archive, String filename, Long expectedRevision) {
        auth.requireReady(actor);
        auth.requireAdmin(actor);
        if (filename != null
                && !filename.isBlank()
                && !filename.toLowerCase().endsWith(".tgz")
                && !filename.toLowerCase().endsWith(".tar.gz"))
            bad("Plugin archive must be a .tgz");
        PluginArchives.Manifest manifest = PluginArchives.read(archive, json);
        rejectReservedPackage(manifest.name());
        String id = PluginArchives.catalogId(manifest.name());
        String org = actor.organizationId();
        db.queryForObject("select id from organizations where id=? for update", String.class, org);
        StoredPlugin current = storedPlugin(org);
        if (expectedRevision != null && current.revision() != expectedRevision)
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT, "Plugin catalog changed; refresh before saving");
        Plugin existing =
                current.plugins().stream()
                        .filter(item -> item.id().equals(id))
                        .findFirst()
                        .orElse(null);
        if (existing != null && "bundled".equals(existing.source()))
            bad("Cannot replace a bundled plugin with an upload");
        if (existing == null && current.plugins().size() >= 128) bad("Too many plugin entries");
        String digest = PluginArchives.sha256(archive);
        Plugin uploaded =
                new Plugin(
                        id,
                        existing == null ? manifest.displayName() : existing.displayName(),
                        existing == null ? manifest.description() : existing.description(),
                        "uploaded",
                        manifest.name(),
                        manifest.version(),
                        digest,
                        existing == null || existing.enabled());
        List<Plugin> next = new ArrayList<>();
        boolean replaced = false;
        for (Plugin item : current.plugins()) {
            if (item.id().equals(id)) {
                next.add(uploaded);
                replaced = true;
            } else next.add(item);
        }
        if (!replaced) next.add(uploaded);
        persistPlugin(org, current.revision(), next);
        upsertArchive(org, id, digest, archive);
        audit.record(actor, "organization.tooling.plugin.uploaded", id);
        return readPlugins(actor);
    }

    @Transactional
    public PluginArchive downloadPluginArchive(AuthService.Actor actor, String pluginId) {
        auth.requireReady(actor);
        auth.requireAdmin(actor);
        storedPlugin(actor.organizationId());
        PluginArchive archive = storedArchive(actor.organizationId(), pluginId);
        audit.record(actor, "organization.tooling.plugin.archive.downloaded", pluginId);
        return archive;
    }

    public String revealEnv(AuthService.Actor actor, String mcpId, String envName) {
        return revealSecret(actor, mcpId, envName, true);
    }

    public String revealHeader(AuthService.Actor actor, String mcpId, String headerName) {
        return revealSecret(actor, mcpId, headerName, false);
    }

    private String revealSecret(
            AuthService.Actor actor, String mcpId, String fieldName, boolean env) {
        auth.requireReady(actor);
        auth.requireAdmin(actor);
        McpServer mcp =
                storedMcp(actor.organizationId()).mcps().stream()
                        .filter(item -> item.id().equals(mcpId))
                        .findFirst()
                        .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
        List<SecretField> fields = env ? mcp.env() : mcp.headers();
        SecretField field =
                fields.stream()
                        .filter(item -> item.name().equals(fieldName) && item.hasValue())
                        .findFirst()
                        .orElseThrow(
                                () ->
                                        new ResponseStatusException(
                                                HttpStatus.NOT_FOUND,
                                                "Secret value not configured"));
        String value =
                secrets.cryptOrganizationTooling(false, actor.organizationId(), field.value());
        // audit_events.target_id is varchar(64): the MCP id fits, "id/fieldName" does not.
        audit.record(
                actor,
                env
                        ? "organization.tooling.mcp.env.viewed"
                        : "organization.tooling.mcp.header.viewed",
                mcpId);
        return value;
    }

    public List<Assignment> listAssignments(AuthService.Actor actor) {
        auth.requireReady(actor);
        auth.requireAdmin(actor);
        // Cleared overrides keep their row (for the revision) but are not rules any more.
        return db
                .query(
                        "select scope_type,scope_id,revision,assignment_json from organization_tooling_assignments where organization_id=? order by scope_type,scope_id",
                        (rs, n) ->
                                decodeAssignment(
                                        rs.getString(1),
                                        rs.getString(2),
                                        rs.getLong(3),
                                        rs.getString(4)),
                        actor.organizationId())
                .stream()
                .filter(
                        item ->
                                !item.mcp().isEmpty()
                                        || !item.skill().isEmpty()
                                        || !item.plugin().isEmpty())
                .toList();
    }

    @Transactional
    public Assignment readAssignment(AuthService.Actor actor, String scopeType, String scopeId) {
        auth.requireReady(actor);
        auth.requireAdmin(actor);
        validateScope(actor.organizationId(), scopeType, scopeId);
        storedPlugin(actor.organizationId());
        return storedAssignment(actor.organizationId(), scopeType, scopeId)
                .map(
                        stored ->
                                new Assignment(
                                        scopeType,
                                        scopeId,
                                        stored.revision(),
                                        stored.mcp(),
                                        stored.skill(),
                                        stored.plugin()))
                .orElse(new Assignment(scopeType, scopeId, 0, Map.of(), Map.of(), Map.of()));
    }

    @Transactional
    public Assignment updateAssignment(
            AuthService.Actor actor, String scopeType, String scopeId, AssignmentUpdate update) {
        auth.requireReady(actor);
        auth.requireAdmin(actor);
        if (update == null || update.expectedRevision() < 0) bad("Invalid tooling assignment");
        validateScope(actor.organizationId(), scopeType, scopeId);
        String org = actor.organizationId();
        db.queryForObject("select id from organizations where id=? for update", String.class, org);
        Set<String> mcpIds =
                storedMcp(org).mcps().stream().map(McpServer::id).collect(Collectors.toSet());
        Set<String> skillIds =
                storedSkill(org).skills().stream().map(Skill::id).collect(Collectors.toSet());
        Set<String> pluginIds =
                storedPlugin(org).plugins().stream().map(Plugin::id).collect(Collectors.toSet());
        StoredAssignment current =
                storedAssignment(org, scopeType, scopeId)
                        .orElse(new StoredAssignment(0, Map.of(), Map.of(), Map.of()));
        if (current.revision() != update.expectedRevision())
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT, "Tooling assignment changed; refresh before saving");

        Map<String, Boolean> mcp =
                update.mcp() == null ? current.mcp() : normalizeOverrides(update.mcp(), mcpIds);
        Map<String, Boolean> skill =
                update.skill() == null
                        ? current.skill()
                        : normalizeOverrides(update.skill(), skillIds);
        Map<String, Boolean> plugin =
                update.plugin() == null
                        ? current.plugin()
                        : normalizeOverrides(update.plugin(), pluginIds);
        boolean cleared = mcp.isEmpty() && skill.isEmpty() && plugin.isEmpty();
        try {
            String payload =
                    json.writeValueAsString(Map.of("mcp", mcp, "skill", skill, "plugin", plugin));
            // An existing row is updated even when cleared: deleting it would restart the revision
            // at 0
            // and let a writer holding an old revision overwrite a later re-created override.
            if (current.revision() == 0) {
                if (cleared)
                    return new Assignment(scopeType, scopeId, 0, Map.of(), Map.of(), Map.of());
                db.update(
                        "insert into organization_tooling_assignments(organization_id,scope_type,scope_id,revision,assignment_json) values(?,?,?,1,?)",
                        org,
                        scopeType,
                        scopeId,
                        payload);
            } else if (db.update(
                            "update organization_tooling_assignments set revision=?,assignment_json=? where organization_id=? and scope_type=? and scope_id=? and revision=?",
                            current.revision() + 1,
                            payload,
                            org,
                            scopeType,
                            scopeId,
                            current.revision())
                    != 1) {
                throw new ResponseStatusException(HttpStatus.CONFLICT);
            }
        } catch (ResponseStatusException e) {
            throw e;
        } catch (Exception e) {
            throw new IllegalStateException("Cannot save tooling assignment", e);
        }
        // The target is the department or member id alone, like every other audit target.
        audit.record(
                actor,
                cleared
                        ? "organization.tooling.assignment.cleared"
                        : "organization.tooling.assignment.updated",
                scopeId);
        return readAssignment(actor, scopeType, scopeId);
    }

    @Transactional
    public Effective resolveForMember(AuthService.Actor actor) {
        auth.requireReady(actor);
        // The console cookie must not be able to pull decrypted secrets: that would bypass the
        // audited reveal endpoints. Desktop sessions only.
        if (actor.console())
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Desktop session required");
        licenses.requireUsable(actor.organizationId());
        String org = actor.organizationId();
        StoredMcp mcpCatalog = storedMcp(org);
        StoredSkill skillCatalog = storedSkill(org);
        StoredPlugin pluginCatalog = storedPlugin(org);
        // department_id is NULL for a member without a department; Stream.findFirst() throws on a
        // null element, so read the row by index.
        List<String> departmentRows =
                db.query(
                        "select department_id from member_profiles where member_id=?",
                        (rs, n) -> rs.getString(1),
                        actor.id());
        String departmentId = departmentRows.isEmpty() ? null : departmentRows.get(0);
        StoredAssignment member =
                storedAssignment(org, "MEMBER", actor.id())
                        .orElse(new StoredAssignment(0, Map.of(), Map.of(), Map.of()));

        // Layers are applied in order, so later ones win: root department ... nearest department,
        // member.
        List<Map<String, Boolean>> mcpLayers = new ArrayList<>();
        List<Map<String, Boolean>> skillLayers = new ArrayList<>();
        List<Map<String, Boolean>> pluginLayers = new ArrayList<>();
        long departmentRevision = 0;
        for (String id : departmentChainFromRoot(org, departmentId)) {
            StoredAssignment department = storedAssignment(org, "DEPARTMENT", id).orElse(null);
            if (department == null) continue;
            departmentRevision += department.revision();
            mcpLayers.add(department.mcp());
            skillLayers.add(department.skill());
            pluginLayers.add(department.plugin());
        }
        mcpLayers.add(member.mcp());
        skillLayers.add(member.skill());
        pluginLayers.add(member.plugin());

        // Everything delivered is in effect for this member, so `enabled` is always true here
        // (the catalog flag is only the organization default).
        List<McpServer> mcps = new ArrayList<>();
        for (McpServer item : mcpCatalog.mcps()) {
            if (resolveEnabled(item.enabled(), mcpLayers, item.id()))
                mcps.add(decryptMcp(org, item));
        }
        List<Skill> skills = new ArrayList<>();
        for (Skill item : skillCatalog.skills()) {
            if (resolveEnabled(item.enabled(), skillLayers, item.id()))
                skills.add(
                        new Skill(item.id(), item.displayName(), item.kind(), item.body(), true));
        }
        List<Plugin> plugins = new ArrayList<>();
        for (Plugin item : pluginCatalog.plugins()) {
            if (resolveEnabled(item.enabled(), pluginLayers, item.id()))
                plugins.add(
                        new Plugin(
                                item.id(),
                                item.displayName(),
                                item.description(),
                                item.source(),
                                item.packageName(),
                                item.version(),
                                item.sha256(),
                                true));
        }
        Delivered delivered =
                new Delivered(List.copyOf(mcps), List.copyOf(skills), List.copyOf(plugins));
        return new Effective(
                mcpCatalog.revision(),
                skillCatalog.revision(),
                pluginCatalog.revision(),
                departmentRevision,
                member.revision(),
                fingerprint(delivered),
                delivered.mcps(),
                delivered.skills(),
                delivered.plugins());
    }

    public PluginArchive downloadMemberPluginArchive(AuthService.Actor actor, String pluginId) {
        Effective effective = resolveForMember(actor);
        Plugin plugin =
                effective.plugins().stream()
                        .filter(item -> item.id().equals(pluginId))
                        .findFirst()
                        .orElseThrow(
                                () ->
                                        new ResponseStatusException(
                                                HttpStatus.FORBIDDEN, "Plugin is not assigned"));
        if (!"uploaded".equals(plugin.source()))
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Plugin archive not found");
        return storedArchive(actor.organizationId(), pluginId);
    }

    /**
     * The member's department and its ancestors, root first. Empty when the member has no
     * department.
     */
    private List<String> departmentChainFromRoot(String org, String departmentId) {
        if (departmentId == null || departmentId.isBlank()) return List.of();
        Map<String, String> parents = new HashMap<>();
        db.query(
                "select id,parent_id from departments where organization_id=?",
                rs -> {
                    parents.put(rs.getString(1), rs.getString(2));
                },
                org);
        List<String> chain = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        String cursor = departmentId;
        // `seen` stops a cycle; OrganizationController already refuses to create one.
        while (cursor != null
                && !cursor.isBlank()
                && parents.containsKey(cursor)
                && seen.add(cursor)) {
            chain.add(0, cursor);
            cursor = parents.get(cursor);
        }
        return chain;
    }

    private String fingerprint(Delivered delivered) {
        try {
            byte[] digest =
                    MessageDigest.getInstance("SHA-256").digest(json.writeValueAsBytes(delivered));
            return HexFormat.of().formatHex(digest);
        } catch (Exception e) {
            throw new IllegalStateException("Cannot fingerprint tooling", e);
        }
    }

    private McpCatalog maskMcp(StoredMcp catalog) {
        List<McpServer> mcps =
                catalog.mcps().stream()
                        .map(
                                item ->
                                        new McpServer(
                                                item.id(),
                                                item.displayName(),
                                                item.transport(),
                                                item.command(),
                                                item.args(),
                                                item.url(),
                                                maskSecrets(item.headers()),
                                                maskSecrets(item.env()),
                                                item.enabled()))
                        .toList();
        return new McpCatalog(catalog.revision(), mcps);
    }

    private static List<SecretField> maskSecrets(List<SecretField> fields) {
        return fields.stream()
                .map(field -> new SecretField(field.name(), field.hasValue(), null))
                .toList();
    }

    private McpServer decryptMcp(String org, McpServer item) {
        return new McpServer(
                item.id(),
                item.displayName(),
                item.transport(),
                item.command(),
                item.args(),
                item.url(),
                decryptSecrets(org, item.headers()),
                decryptSecrets(org, item.env()),
                true);
    }

    private List<SecretField> decryptSecrets(String org, List<SecretField> fields) {
        return fields.stream()
                .map(
                        field ->
                                new SecretField(
                                        field.name(),
                                        field.hasValue(),
                                        field.hasValue()
                                                ? secrets.cryptOrganizationTooling(
                                                        false, org, field.value())
                                                : null))
                .toList();
    }

    private StoredMcp storedMcp(String org) {
        var rows =
                db.query(
                        "select revision,mcps_json from organization_tooling_mcp where organization_id=?",
                        (rs, n) ->
                                new StoredMcp(
                                        rs.getLong(1),
                                        decodeList(
                                                rs.getString(2),
                                                new TypeReference<List<McpServer>>() {})),
                        org);
        return rows.isEmpty() ? new StoredMcp(0, List.of()) : rows.get(0);
    }

    private StoredSkill storedSkill(String org) {
        var rows =
                db.query(
                        "select revision,skills_json from organization_tooling_skills where organization_id=?",
                        (rs, n) ->
                                new StoredSkill(
                                        rs.getLong(1),
                                        decodeList(
                                                rs.getString(2),
                                                new TypeReference<List<Skill>>() {})),
                        org);
        return rows.isEmpty() ? new StoredSkill(0, List.of()) : rows.get(0);
    }

    private StoredPlugin storedPlugin(String org) {
        var rows =
                db.query(
                        "select revision,plugins_json from organization_tooling_plugins where organization_id=?",
                        (rs, n) ->
                                new StoredPlugin(
                                        rs.getLong(1),
                                        decodeList(
                                                rs.getString(2),
                                                new TypeReference<List<Plugin>>() {})),
                        org);
        if (!rows.isEmpty()) return reconcileStoredPlugins(org, rows.get(0));
        db.queryForObject("select id from organizations where id=? for update", String.class, org);
        rows =
                db.query(
                        "select revision,plugins_json from organization_tooling_plugins where organization_id=?",
                        (rs, n) ->
                                new StoredPlugin(
                                        rs.getLong(1),
                                        decodeList(
                                                rs.getString(2),
                                                new TypeReference<List<Plugin>>() {})),
                        org);
        if (!rows.isEmpty()) return reconcileStoredPlugins(org, rows.get(0));
        List<Plugin> seed = bundledPluginSeed();
        persistPlugin(org, 0, seed);
        return new StoredPlugin(1, seed);
    }

    /**
     * Automatically prune retired or core-mandatory bundled entries from legacy catalogs seeded
     * before M10 alignment, keeping all valid bundled settings and uploaded plugins intact.
     */
    private StoredPlugin reconcileStoredPlugins(String org, StoredPlugin stored) {
        boolean needsPrune =
                stored.plugins().stream()
                        .anyMatch(
                                item ->
                                        "bundled".equals(item.source())
                                                && (RETIRED_PACKAGES.contains(item.packageName())
                                                        || RESERVED_PACKAGES.contains(
                                                                item.packageName())));
        if (!needsPrune) return stored;
        db.queryForObject("select id from organizations where id=? for update", String.class, org);
        List<Plugin> cleaned =
                stored.plugins().stream()
                        .filter(
                                item ->
                                        !("bundled".equals(item.source())
                                                && (RETIRED_PACKAGES.contains(item.packageName())
                                                        || RESERVED_PACKAGES.contains(
                                                                item.packageName()))))
                        .toList();
        persistPlugin(org, stored.revision(), cleaned);
        Set<String> keptIds = cleaned.stream().map(Plugin::id).collect(Collectors.toSet());
        pruneOverrides(org, "plugin", keptIds);
        return new StoredPlugin(stored.revision() + 1, cleaned);
    }

    private <T> List<T> decodeList(String payload, TypeReference<List<T>> type) {
        try {
            List<T> value = json.readValue(payload, type);
            return value == null ? List.of() : value;
        } catch (Exception e) {
            throw new IllegalStateException("Invalid tooling payload");
        }
    }

    private void persistMcp(String org, long currentRevision, List<McpServer> next) {
        try {
            String payload = json.writeValueAsString(next);
            if (currentRevision == 0) {
                db.update(
                        "insert into organization_tooling_mcp(organization_id,revision,mcps_json) values(?,1,?)",
                        org,
                        payload);
            } else if (db.update(
                            "update organization_tooling_mcp set revision=?,mcps_json=? where organization_id=? and revision=?",
                            currentRevision + 1,
                            payload,
                            org,
                            currentRevision)
                    != 1) {
                throw new ResponseStatusException(HttpStatus.CONFLICT);
            }
        } catch (ResponseStatusException e) {
            throw e;
        } catch (Exception e) {
            throw new IllegalStateException("Cannot save MCP catalog", e);
        }
    }

    private void persistSkill(String org, long currentRevision, List<Skill> next) {
        try {
            String payload = json.writeValueAsString(next);
            if (currentRevision == 0) {
                db.update(
                        "insert into organization_tooling_skills(organization_id,revision,skills_json) values(?,1,?)",
                        org,
                        payload);
            } else if (db.update(
                            "update organization_tooling_skills set revision=?,skills_json=? where organization_id=? and revision=?",
                            currentRevision + 1,
                            payload,
                            org,
                            currentRevision)
                    != 1) {
                throw new ResponseStatusException(HttpStatus.CONFLICT);
            }
        } catch (ResponseStatusException e) {
            throw e;
        } catch (Exception e) {
            throw new IllegalStateException("Cannot save Skill catalog", e);
        }
    }

    private void persistPlugin(String org, long currentRevision, List<Plugin> next) {
        try {
            String payload = json.writeValueAsString(next);
            if (currentRevision == 0) {
                db.update(
                        "insert into organization_tooling_plugins(organization_id,revision,plugins_json) values(?,1,?)",
                        org,
                        payload);
            } else if (db.update(
                            "update organization_tooling_plugins set revision=?,plugins_json=? where organization_id=? and revision=?",
                            currentRevision + 1,
                            payload,
                            org,
                            currentRevision)
                    != 1) {
                throw new ResponseStatusException(HttpStatus.CONFLICT);
            }
        } catch (ResponseStatusException e) {
            throw e;
        } catch (Exception e) {
            throw new IllegalStateException("Cannot save plugin catalog", e);
        }
    }

    /**
     * Drop overrides for catalog ids that are no longer present. Empty rows stay, with a new
     * revision.
     */
    private void pruneOverrides(String org, String kind, Set<String> kept) {
        var rows =
                db.query(
                        "select scope_type,scope_id,revision,assignment_json from organization_tooling_assignments where organization_id=?",
                        (rs, n) ->
                                decodeAssignment(
                                        rs.getString(1),
                                        rs.getString(2),
                                        rs.getLong(3),
                                        rs.getString(4)),
                        org);
        for (Assignment row : rows) {
            Map<String, Boolean> mcp = new LinkedHashMap<>(row.mcp());
            Map<String, Boolean> skill = new LinkedHashMap<>(row.skill());
            Map<String, Boolean> plugin = new LinkedHashMap<>(row.plugin());
            Map<String, Boolean> side =
                    "mcp".equals(kind) ? mcp : "skill".equals(kind) ? skill : plugin;
            if (!side.keySet().removeIf(id -> !kept.contains(id))) continue;
            try {
                String payload =
                        json.writeValueAsString(
                                Map.of("mcp", mcp, "skill", skill, "plugin", plugin));
                db.update(
                        "update organization_tooling_assignments set revision=?,assignment_json=? where organization_id=? and scope_type=? and scope_id=? and revision=?",
                        row.revision() + 1,
                        payload,
                        org,
                        row.scopeType(),
                        row.scopeId(),
                        row.revision());
            } catch (Exception e) {
                throw new IllegalStateException("Cannot save tooling assignment", e);
            }
        }
    }

    private Optional<StoredAssignment> storedAssignment(
            String org, String scopeType, String scopeId) {
        var rows =
                db.query(
                        "select revision,assignment_json from organization_tooling_assignments where organization_id=? and scope_type=? and scope_id=?",
                        (rs, n) -> {
                            Assignment decoded =
                                    decodeAssignment(
                                            scopeType, scopeId, rs.getLong(1), rs.getString(2));
                            return new StoredAssignment(
                                    decoded.revision(),
                                    decoded.mcp(),
                                    decoded.skill(),
                                    decoded.plugin());
                        },
                        org,
                        scopeType,
                        scopeId);
        return rows.stream().findFirst();
    }

    private Assignment decodeAssignment(
            String scopeType, String scopeId, long revision, String payload) {
        try {
            Map<String, Object> root = json.readValue(payload, new TypeReference<>() {});
            Map<String, Boolean> mcp =
                    json.convertValue(root.getOrDefault("mcp", Map.of()), new TypeReference<>() {});
            Map<String, Boolean> skill =
                    json.convertValue(
                            root.getOrDefault("skill", Map.of()), new TypeReference<>() {});
            Map<String, Boolean> plugin =
                    json.convertValue(
                            root.getOrDefault("plugin", Map.of()), new TypeReference<>() {});
            return new Assignment(
                    scopeType,
                    scopeId,
                    revision,
                    mcp == null ? Map.of() : Map.copyOf(mcp),
                    skill == null ? Map.of() : Map.copyOf(skill),
                    plugin == null ? Map.of() : Map.copyOf(plugin));
        } catch (Exception e) {
            throw new IllegalStateException("Invalid tooling assignment");
        }
    }

    private void validateScope(String org, String scopeType, String scopeId) {
        if (!List.of("DEPARTMENT", "MEMBER").contains(scopeType))
            bad("scopeType must be DEPARTMENT or MEMBER");
        if (scopeId == null || scopeId.isBlank() || scopeId.length() > 128) bad("Invalid scope id");
        if ("DEPARTMENT".equals(scopeType)) {
            Integer count =
                    db.queryForObject(
                            "select count(*) from departments where organization_id=? and id=?",
                            Integer.class,
                            org,
                            scopeId);
            if (count == null || count == 0)
                throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Department not found");
        } else {
            Integer count =
                    db.queryForObject(
                            "select count(*) from members where organization_id=? and id=?",
                            Integer.class,
                            org,
                            scopeId);
            if (count == null || count == 0)
                throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Member not found");
        }
    }

    private Map<String, Boolean> normalizeOverrides(
            Map<String, Boolean> input, Set<String> knownIds) {
        Map<String, Boolean> result = new LinkedHashMap<>();
        if (input == null) return result;
        if (input.size() > 128) bad("Too many overrides");
        for (var entry : input.entrySet()) {
            if (entry.getKey() == null
                    || entry.getValue() == null
                    || !knownIds.contains(entry.getKey())) continue;
            result.put(entry.getKey(), entry.getValue());
        }
        return result;
    }

    private static boolean resolveEnabled(
            boolean orgDefault, List<Map<String, Boolean>> layers, String id) {
        boolean enabled = orgDefault;
        for (Map<String, Boolean> layer : layers) {
            Boolean override = layer.get(id);
            if (override != null) enabled = override;
        }
        return enabled;
    }

    private McpServer validateMcp(McpServer input) {
        // At most 64 characters: the id is the audit target when a secret is viewed (varchar(64)).
        if (input == null || input.id() == null || !input.id().matches("[a-z][a-z0-9_-]{0,63}"))
            bad("Invalid MCP id");
        if (input.displayName() == null
                || input.displayName().isBlank()
                || input.displayName().length() > 128) bad("Invalid MCP display name");
        if (input.transport() == null
                || !List.of("stdio", "sse", "http", "streamable-http").contains(input.transport()))
            bad("Invalid MCP transport");
        if (input.args() != null && input.args().stream().anyMatch(Objects::isNull))
            bad("Invalid MCP arg");
        List<String> args = input.args() == null ? List.of() : List.copyOf(input.args());
        if (args.size() > 32) bad("Too many MCP args");
        for (String arg : args)
            if (arg.length() > 1024 || arg.chars().anyMatch(Character::isISOControl))
                bad("Invalid MCP arg");
        List<SecretField> headers = validateSecrets(input.headers(), "header");
        List<SecretField> env = validateSecrets(input.env(), "env");
        String command = blankToNull(input.command());
        String url = blankToNull(input.url());
        if ("stdio".equals(input.transport())) {
            if (command == null
                    || command.length() > 512
                    || command.chars().anyMatch(Character::isISOControl))
                bad("stdio MCP requires command");
            if (url != null) bad("stdio MCP cannot set url");
            if (!headers.isEmpty()) bad("stdio MCP cannot set headers");
        } else {
            if (command != null || !args.isEmpty())
                bad(input.transport() + " MCP cannot set command/args");
            validateUrl(url);
        }
        return new McpServer(
                input.id(),
                input.displayName().trim(),
                input.transport(),
                command,
                args,
                url,
                headers,
                env,
                input.enabled());
    }

    private List<SecretField> validateSecrets(List<SecretField> input, String kind) {
        if (input != null && input.stream().anyMatch(Objects::isNull))
            bad("Invalid MCP " + kind + " name");
        List<SecretField> fields = input == null ? List.of() : List.copyOf(input);
        if (fields.size() > 32) bad("Too many MCP " + kind + "s");
        Set<String> names = new HashSet<>();
        for (SecretField field : fields) {
            if (field == null || field.name() == null) bad("Invalid MCP " + kind + " name");
            String namePattern =
                    "header".equals(kind) ? "[A-Za-z0-9-]{1,64}" : "[A-Za-z_][A-Za-z0-9_]{0,63}";
            if (!field.name().matches(namePattern) || !names.add(field.name()))
                bad("Invalid MCP " + kind + " name");
            if (field.value() != null
                    && (field.value().length() > 8192
                            || field.value().chars().anyMatch(Character::isISOControl))) {
                bad("Invalid MCP " + kind + " value");
            }
        }
        return fields;
    }

    private Plugin validatePluginUpdate(Plugin incoming, Plugin previous) {
        if (incoming == null || previous == null) bad("Unknown plugin id");
        if (incoming.displayName() == null
                || incoming.displayName().isBlank()
                || incoming.displayName().length() > 128) bad("Invalid plugin display name");
        String description = incoming.description() == null ? "" : incoming.description();
        if (description.length() > 2000) bad("Invalid plugin description");
        if ("bundled".equals(previous.source())) {
            if (incoming.packageName() != null
                    && !incoming.packageName().isBlank()
                    && !previous.packageName().equals(incoming.packageName()))
                bad("Bundled plugin package name cannot change");
            return new Plugin(
                    previous.id(),
                    incoming.displayName().trim(),
                    description,
                    "bundled",
                    previous.packageName(),
                    previous.version(),
                    null,
                    incoming.enabled());
        }
        if (!"uploaded".equals(previous.source())) bad("Invalid plugin source");
        return new Plugin(
                previous.id(),
                incoming.displayName().trim(),
                description,
                "uploaded",
                previous.packageName(),
                previous.version(),
                previous.sha256(),
                incoming.enabled());
    }

    private static void rejectReservedPackage(String packageName) {
        if (RESERVED_PACKAGES.contains(packageName))
            bad("This plugin is part of the core runtime and cannot be catalogued");
        if (RETIRED_PACKAGES.contains(packageName))
            bad("This plugin has been retired and cannot be catalogued");
    }

    private void upsertArchive(String org, String pluginId, String sha256, byte[] archive) {
        int updated =
                db.update(
                        "update organization_tooling_plugin_archives set sha256=?,size_bytes=?,archive_bytes=? where organization_id=? and plugin_id=?",
                        sha256,
                        archive.length,
                        archive,
                        org,
                        pluginId);
        if (updated == 0)
            db.update(
                    "insert into organization_tooling_plugin_archives(organization_id,plugin_id,sha256,size_bytes,archive_bytes) values(?,?,?,?,?)",
                    org,
                    pluginId,
                    sha256,
                    archive.length,
                    archive);
    }

    private PluginArchive storedArchive(String org, String pluginId) {
        if (pluginId == null || pluginId.isBlank())
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Plugin archive not found");
        var rows =
                db.query(
                        "select plugin_id,sha256,size_bytes,archive_bytes from organization_tooling_plugin_archives where organization_id=? and plugin_id=?",
                        (rs, n) ->
                                new PluginArchive(
                                        rs.getString(1),
                                        rs.getString(2),
                                        rs.getLong(3),
                                        rs.getBytes(4)),
                        org,
                        pluginId);
        if (rows.isEmpty())
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Plugin archive not found");
        return rows.get(0);
    }

    private void dropRemovedArchives(String org, Set<String> kept) {
        var ids =
                db.query(
                        "select plugin_id from organization_tooling_plugin_archives where organization_id=?",
                        (rs, n) -> rs.getString(1),
                        org);
        for (String id : ids) {
            if (!kept.contains(id))
                db.update(
                        "delete from organization_tooling_plugin_archives where organization_id=? and plugin_id=?",
                        org,
                        id);
        }
    }

    private static List<Plugin> bundledPluginSeed() {
        List<Plugin> seed = new ArrayList<>();
        for (BundledSeed row : BUNDLED_PLUGIN_SEED) {
            seed.add(
                    new Plugin(
                            row.id(),
                            row.displayName(),
                            row.description(),
                            "bundled",
                            row.packageName(),
                            row.version(),
                            null,
                            row.defaultEnabled()));
        }
        return List.copyOf(seed);
    }

    private Skill validateSkill(Skill input) {
        if (input == null || input.id() == null || !input.id().matches("[a-z][a-z0-9_-]{0,63}"))
            bad("Invalid Skill id");
        if (input.displayName() == null
                || input.displayName().isBlank()
                || input.displayName().length() > 128) bad("Invalid Skill display name");
        if (!Objects.equals(input.kind(), "markdown")) bad("Skill kind must be markdown");
        if (input.body() == null || input.body().isBlank() || input.body().length() > 200_000)
            bad("Invalid Skill body");
        return new Skill(
                input.id(), input.displayName().trim(), "markdown", input.body(), input.enabled());
    }

    private McpServer mergeMcpSecrets(String org, McpServer incoming, McpServer previous) {
        return new McpServer(
                incoming.id(),
                incoming.displayName(),
                incoming.transport(),
                incoming.command(),
                incoming.args(),
                incoming.url(),
                mergeSecretFields(
                        org,
                        "header",
                        incoming.headers(),
                        previous == null ? List.of() : previous.headers()),
                mergeSecretFields(
                        org, "env", incoming.env(), previous == null ? List.of() : previous.env()),
                incoming.enabled());
    }

    private List<SecretField> mergeSecretFields(
            String org, String kind, List<SecretField> incoming, List<SecretField> previous) {
        Map<String, SecretField> previousByName = new HashMap<>();
        for (SecretField field : previous) previousByName.put(field.name(), field);
        List<SecretField> next = new ArrayList<>();
        for (SecretField field : incoming) {
            String encrypted =
                    previousByName.containsKey(field.name())
                            ? previousByName.get(field.name()).value()
                            : "";
            boolean had =
                    previousByName.containsKey(field.name())
                            && previousByName.get(field.name()).hasValue();
            if (field.value() != null && !field.value().isEmpty()) {
                encrypted = secrets.cryptOrganizationTooling(true, org, field.value());
                had = true;
            } else if (!had) {
                // The caller left the value blank to keep a stored one, but stored values are
                // matched by
                // MCP id + field name and either was renamed. Refuse rather than drop the secret
                // silently.
                if (field.hasValue())
                    bad(
                            "Enter the value of MCP "
                                    + kind
                                    + " '"
                                    + field.name()
                                    + "' again: it cannot be kept after renaming the MCP id or the "
                                    + kind);
                encrypted = "";
            }
            next.add(
                    new SecretField(
                            field.name(),
                            had && encrypted != null && !encrypted.isEmpty(),
                            had ? encrypted : ""));
        }
        return List.copyOf(next);
    }

    private static void validateUrl(String url) {
        if (url == null || url.length() > 1024) bad("MCP URL required");
        try {
            URI uri = URI.create(url);
            String scheme = uri.getScheme();
            if (!("https".equals(scheme) || "http".equals(scheme))
                    || uri.getHost() == null
                    || uri.getUserInfo() != null
                    || uri.getFragment() != null) {
                bad("MCP URL must be http(s) without userinfo/fragment");
            }
        } catch (ResponseStatusException e) {
            throw e;
        } catch (Exception e) {
            bad("MCP URL must be http(s) without userinfo/fragment");
        }
    }

    private static String blankToNull(String value) {
        if (value == null) return null;
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    private static void bad(String message) {
        throw new ResponseStatusException(HttpStatus.BAD_REQUEST, message);
    }
}
