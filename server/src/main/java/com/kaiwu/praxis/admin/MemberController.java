package com.kaiwu.praxis.admin;

import com.kaiwu.praxis.admin.license.LicenseService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api")
public class MemberController {
    private final JdbcTemplate db;
    private final AuthService auth;
    private final LicenseService licenses;
    private final AuditLog audit;

    public MemberController(
            JdbcTemplate db, AuthService auth, LicenseService licenses, AuditLog audit) {
        this.audit = audit;
        this.db = db;
        this.auth = auth;
        this.licenses = licenses;
    }

    public record Member(
            String id,
            String email,
            String displayName,
            String role,
            boolean active,
            boolean mustChangePassword,
            int revision) {}

    public record NewMember(
            @Email @NotBlank String email,
            @NotBlank @Size(max = 120) String displayName,
            @NotBlank String role,
            String departmentId,
            @Size(max = 64) String username,
            @Size(max = 64) String employeeNumber,
            @Size(max = 64) String jobTitle) {}

    public record CreatedMember(Member member, String temporaryPassword) {}

    public record UpdateMember(String role, Boolean active, int expectedRevision) {}

    @GetMapping("/members")
    public List<Member> directory(
            @RequestHeader(value = "Authorization", required = false) String bearer) {
        var actor = auth.actor(bearer);
        auth.requireReady(actor);
        return db.query(
                "select id,email,display_name,role,active,must_change_password,revision from members where organization_id=? and active=true and (not exists(select 1 from organization_policies where organization_id=members.organization_id and directory_scope='DEPARTMENT') or coalesce((select department_id from member_profiles where member_id=members.id),'')=coalesce((select department_id from member_profiles where member_id=?),'')) order by display_name",
                (rs, n) ->
                        new Member(
                                rs.getString("id"),
                                rs.getString("email"),
                                rs.getString("display_name"),
                                rs.getString("role"),
                                rs.getBoolean("active"),
                                rs.getBoolean("must_change_password"),
                                rs.getInt("revision")),
                actor.organizationId(),
                actor.id());
    }

    @GetMapping("/admin/members")
    public List<Member> all(
            @RequestHeader(value = "Authorization", required = false) String bearer) {
        var actor = auth.actor(bearer);
        auth.requireReady(actor);
        auth.requireAdmin(actor);
        return members(actor.organizationId(), false);
    }

    @PostMapping("/admin/members")
    @ResponseStatus(HttpStatus.CREATED)
    @Transactional
    public CreatedMember create(
            @RequestHeader(value = "Authorization", required = false) String bearer,
            @Valid @RequestBody NewMember request) {
        var actor = auth.actor(bearer);
        auth.requireReady(actor);
        auth.requireAdmin(actor);
        if (!List.of("ADMIN", "MEMBER").contains(request.role())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid role");
        }
        if (request.role().equals("ADMIN") && !actor.role().equals("OWNER"))
            throw new ResponseStatusException(
                    HttpStatus.FORBIDDEN, "Only owner may appoint admins");
        if (!actor.consoleOperator()) licenses.requireSeat(actor.organizationId());
        String id = UUID.randomUUID().toString();
        String temporaryPassword = auth.newTemporaryPassword();
        try {
            db.update(
                    "insert into members(id,organization_id,email,display_name,role,password_hash,must_change_password,active,revision) values (?,?,?,?,?,?,true,true,1)",
                    id,
                    actor.organizationId(),
                    request.email().trim().toLowerCase(Locale.ROOT),
                    request.displayName().trim(),
                    request.role(),
                    auth.encode(temporaryPassword));
        } catch (DuplicateKeyException e) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Member email already exists");
        }
        saveNewProfile(actor.organizationId(), id, request);
        if (!actor.consoleOperator()) licenses.confirmSeats(actor.organizationId());
        audit.record(actor, "member.created", id);
        return new CreatedMember(
                new Member(
                        id,
                        request.email().trim().toLowerCase(Locale.ROOT),
                        request.displayName().trim(),
                        request.role(),
                        true,
                        true,
                        1),
                temporaryPassword);
    }

    @PatchMapping("/admin/members/{id}")
    @Transactional
    public Member update(
            @RequestHeader(value = "Authorization", required = false) String bearer,
            @PathVariable String id,
            @RequestBody UpdateMember change) {
        var actor = auth.actor(bearer);
        auth.requireReady(actor);
        auth.requireAdmin(actor);
        Member before = member(actor.organizationId(), id);
        if (before.role().equals("OWNER")) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Owner cannot be changed here");
        }
        if (!actor.role().equals("OWNER")
                && (before.role().equals("ADMIN") || "ADMIN".equals(change.role())))
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Only owner may manage admins");
        String role = change.role() == null ? before.role() : change.role();
        if (!List.of("ADMIN", "MEMBER").contains(role)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid role");
        }
        boolean active = change.active() == null ? before.active() : change.active();
        if (!before.active() && active && !actor.consoleOperator())
            licenses.requireSeat(actor.organizationId());
        if (id.equals(actor.id()) && !active) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Cannot disable yourself");
        }
        int changed =
                db.update(
                        "update members set role=?,active=?,revision=revision+1 where id=? and organization_id=? and revision=?",
                        role,
                        active,
                        id,
                        actor.organizationId(),
                        change.expectedRevision());
        if (changed != 1)
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Member changed; refresh first");
        if (!before.active() && active && !actor.consoleOperator())
            licenses.confirmSeats(actor.organizationId());
        if (!active) {
            db.update("delete from auth_sessions where member_id=?", id);
        }
        audit.record(actor, active ? "member.updated" : "member.disabled", id);
        return member(actor.organizationId(), id);
    }

    private void saveNewProfile(String org, String memberId, NewMember request) {
        String departmentId = blank(request.departmentId());
        String username = blank(request.username());
        String employeeNumber = blank(request.employeeNumber());
        String jobTitle = blank(request.jobTitle());
        if (departmentId == null && username == null && employeeNumber == null && jobTitle == null)
            return;
        if (departmentId != null
                && db.queryForObject(
                                "select count(*) from departments where id=? and organization_id=?",
                                Integer.class,
                                departmentId,
                                org)
                        == 0) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "部门不存在");
        if (username != null) {
            username = username.toLowerCase(Locale.ROOT);
            if (!username.matches("[a-z0-9_.-]{2,64}")
                    || List.of("a", "b", "admin").contains(username))
                throw new ResponseStatusException(
                        HttpStatus.BAD_REQUEST, "登录用户名为 2–64 位字母、数字、点、下划线或短横线");
        }
        try {
            db.update(
                    "insert into member_profiles(member_id,organization_id,department_id,username,employee_number,job_title) values(?,?,?,?,?,?)",
                    memberId,
                    org,
                    departmentId,
                    username,
                    employeeNumber,
                    jobTitle);
        } catch (DuplicateKeyException e) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "登录用户名已被使用");
        }
    }

    private static String blank(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }

    private List<Member> members(String org, boolean activeOnly) {
        return db.query(
                "select id,email,display_name,role,active,must_change_password,revision from members where organization_id=?"
                        + (activeOnly ? " and active=true" : "")
                        + " order by display_name",
                (rs, n) ->
                        new Member(
                                rs.getString("id"),
                                rs.getString("email"),
                                rs.getString("display_name"),
                                rs.getString("role"),
                                rs.getBoolean("active"),
                                rs.getBoolean("must_change_password"),
                                rs.getInt("revision")),
                org);
    }

    private Member member(String org, String id) {
        return db
                .query(
                        "select id,email,display_name,role,active,must_change_password,revision from members where organization_id=? and id=?",
                        (rs, n) ->
                                new Member(
                                        rs.getString("id"),
                                        rs.getString("email"),
                                        rs.getString("display_name"),
                                        rs.getString("role"),
                                        rs.getBoolean("active"),
                                        rs.getBoolean("must_change_password"),
                                        rs.getInt("revision")),
                        org,
                        id)
                .stream()
                .findFirst()
                .orElseThrow(
                        () ->
                                new ResponseStatusException(
                                        HttpStatus.NOT_FOUND, "Member not found"));
    }
}
