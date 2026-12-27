package com.kaiwu.praxis.admin;

import java.util.List;
import java.util.Map;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

@RestController
public class ToolingController {
    private final ToolingCatalog tooling;
    private final AuthService auth;

    public ToolingController(ToolingCatalog tooling, AuthService auth) {
        this.tooling = tooling;
        this.auth = auth;
    }

    @GetMapping("/api/admin/tooling/mcp")
    public ResponseEntity<ToolingCatalog.McpCatalog> readMcp(
            @RequestHeader("Authorization") String bearer) {
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(tooling.readMcp(auth.actor(bearer)));
    }

    @PutMapping("/api/admin/tooling/mcp")
    @Transactional
    public ResponseEntity<ToolingCatalog.McpCatalog> updateMcp(
            @RequestHeader("Authorization") String bearer,
            @RequestBody ToolingCatalog.McpUpdate update) {
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(tooling.updateMcp(auth.actor(bearer), update));
    }

    @GetMapping("/api/admin/tooling/skills")
    public ResponseEntity<ToolingCatalog.SkillCatalog> readSkills(
            @RequestHeader("Authorization") String bearer) {
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(tooling.readSkills(auth.actor(bearer)));
    }

    @PutMapping("/api/admin/tooling/skills")
    @Transactional
    public ResponseEntity<ToolingCatalog.SkillCatalog> updateSkills(
            @RequestHeader("Authorization") String bearer,
            @RequestBody ToolingCatalog.SkillUpdate update) {
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(tooling.updateSkills(auth.actor(bearer), update));
    }

    @PostMapping("/api/admin/tooling/mcp/{id}/env/{name}/reveal")
    public ResponseEntity<Map<String, String>> revealEnv(
            @RequestHeader("Authorization") String bearer,
            @PathVariable String id,
            @PathVariable String name) {
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(Map.of("value", tooling.revealEnv(auth.actor(bearer), id, name)));
    }

    @PostMapping("/api/admin/tooling/mcp/{id}/headers/{name}/reveal")
    public ResponseEntity<Map<String, String>> revealHeader(
            @RequestHeader("Authorization") String bearer,
            @PathVariable String id,
            @PathVariable String name) {
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(Map.of("value", tooling.revealHeader(auth.actor(bearer), id, name)));
    }

    @GetMapping("/api/admin/tooling/plugins")
    public ResponseEntity<ToolingCatalog.PluginCatalog> readPlugins(
            @RequestHeader("Authorization") String bearer) {
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(tooling.readPlugins(auth.actor(bearer)));
    }

    @PutMapping("/api/admin/tooling/plugins")
    @Transactional
    public ResponseEntity<ToolingCatalog.PluginCatalog> updatePlugins(
            @RequestHeader("Authorization") String bearer,
            @RequestBody ToolingCatalog.PluginUpdate update) {
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(tooling.updatePlugins(auth.actor(bearer), update));
    }

    @PostMapping("/api/admin/tooling/plugins/upload")
    @Transactional
    public ResponseEntity<ToolingCatalog.PluginCatalog> uploadPlugin(
            @RequestHeader("Authorization") String bearer,
            @RequestParam("file") MultipartFile file,
            @RequestParam(value = "expectedRevision", required = false) Long expectedRevision)
            throws Exception {
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(
                        tooling.uploadPlugin(
                                auth.actor(bearer),
                                file.getBytes(),
                                file.getOriginalFilename(),
                                expectedRevision));
    }

    @GetMapping("/api/admin/tooling/plugins/{id}/archive")
    public ResponseEntity<byte[]> downloadPluginArchive(
            @RequestHeader("Authorization") String bearer, @PathVariable String id) {
        return archiveResponse(tooling.downloadPluginArchive(auth.actor(bearer), id));
    }

    @GetMapping("/api/admin/tooling/assignments")
    public ResponseEntity<List<ToolingCatalog.Assignment>> listAssignments(
            @RequestHeader("Authorization") String bearer) {
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(tooling.listAssignments(auth.actor(bearer)));
    }

    @GetMapping("/api/admin/tooling/assignments/{scopeType}/{scopeId}")
    public ResponseEntity<ToolingCatalog.Assignment> readAssignment(
            @RequestHeader("Authorization") String bearer,
            @PathVariable String scopeType,
            @PathVariable String scopeId) {
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(tooling.readAssignment(auth.actor(bearer), scopeType, scopeId));
    }

    @PutMapping("/api/admin/tooling/assignments/{scopeType}/{scopeId}")
    @Transactional
    public ResponseEntity<ToolingCatalog.Assignment> updateAssignment(
            @RequestHeader("Authorization") String bearer,
            @PathVariable String scopeType,
            @PathVariable String scopeId,
            @RequestBody ToolingCatalog.AssignmentUpdate update) {
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(tooling.updateAssignment(auth.actor(bearer), scopeType, scopeId, update));
    }

    @GetMapping("/api/member/tooling")
    public ResponseEntity<ToolingCatalog.Effective> memberTooling(
            @RequestHeader(value = "Authorization", required = false) String bearer) {
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(tooling.resolveForMember(auth.actor(bearer)));
    }

    @GetMapping("/api/member/tooling/plugins/{id}/archive")
    public ResponseEntity<byte[]> downloadMemberPluginArchive(
            @RequestHeader(value = "Authorization", required = false) String bearer,
            @PathVariable String id) {
        return archiveResponse(tooling.downloadMemberPluginArchive(auth.actor(bearer), id));
    }

    private static ResponseEntity<byte[]> archiveResponse(ToolingCatalog.PluginArchive archive) {
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .contentType(MediaType.parseMediaType("application/gzip"))
                .header(
                        HttpHeaders.CONTENT_DISPOSITION,
                        "attachment; filename=\"" + archive.pluginId() + ".tgz\"")
                .header("X-Plugin-Sha256", archive.sha256())
                .body(archive.bytes());
    }
}
