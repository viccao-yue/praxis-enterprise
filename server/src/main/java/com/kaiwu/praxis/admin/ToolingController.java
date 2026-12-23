package com.kaiwu.praxis.admin;

import java.util.List;
import java.util.Map;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;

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
}
