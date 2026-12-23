package com.kaiwu.praxis.admin;

import java.util.List;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class AuditController {
    private final AuthService auth;
    private final AuditLog audit;

    public AuditController(AuthService auth, AuditLog audit) {
        this.auth = auth;
        this.audit = audit;
    }

    @GetMapping("/api/admin/audit")
    public List<AuditLog.Event> recent(
            @RequestHeader(value = "Authorization", required = false) String bearer) {
        var actor = auth.actor(bearer);
        auth.requireReady(actor);
        auth.requireAdmin(actor);
        return audit.recent(actor.organizationId());
    }
}
