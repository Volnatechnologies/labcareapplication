package com.volna.labcare.api;

import com.volna.labcare.security.LabCarePrincipal;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/administration")
public class AdministrationController {

    private final JdbcTemplate jdbc;
    private final BCryptPasswordEncoder passwordEncoder = new BCryptPasswordEncoder();

    public AdministrationController(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public record BranchRequest(@NotBlank String name, @NotBlank String code, String address, String phone, String email) {}
    public record StaffRequest(
        @NotBlank String fullName, @Email @NotBlank String email, @NotBlank String password,
        @NotBlank String role, UUID branchId, String phone
    ) {}
    public record SettingsRequest(
        String timeZone, String currency, String invoicePrefix, String orderPrefix,
        String laboratoryName, String address, String phone, String email,
        String registrationNumber, String gstin, String reportHeader,
        String reportFooter, String reportSignatory, String reportLogoUrl
    ) {}

    @GetMapping("/settings")
    public Map<String, Object> settings(@AuthenticationPrincipal LabCarePrincipal principal) {
        return jdbc.queryForMap(
            """
            SELECT t.name AS laboratory_name, COALESCE(t.address,'') AS address,
                   COALESCE(t.phone,'') AS phone, COALESCE(t.email,'') AS email,
                   COALESCE(t.registration_number,'') AS registration_number,
                   COALESCE(t.gstin,'') AS gstin,
                   s.time_zone, s.currency, s.invoice_prefix, s.order_prefix,
                   COALESCE(s.report_header,'') AS report_header,
                   COALESCE(s.report_footer,'') AS report_footer,
                   COALESCE(s.report_signatory,'') AS report_signatory,
                   COALESCE(s.report_logo_url,'') AS report_logo_url
            FROM tenant_settings s
            JOIN tenants t ON t.id = s.tenant_id
            WHERE s.tenant_id = ?
            """,
            principal.tenantId()
        );
    }

    @PutMapping("/settings")
    @PreAuthorize("hasAnyRole('LABORATORY_OWNER','LABORATORY_ADMINISTRATOR','BRANCH_MANAGER')")
    @Transactional
    public Map<String, Object> updateSettings(
        @AuthenticationPrincipal LabCarePrincipal principal,
        @Valid @RequestBody SettingsRequest request
    ) {
        jdbc.update(
            """
            UPDATE tenants
            SET name = ?, address = ?, phone = ?, email = ?,
                registration_number = ?, gstin = ?, updated_at = CURRENT_TIMESTAMP
            WHERE id = ?
            """,
            request.laboratoryName(), request.address(), request.phone(), request.email(),
            request.registrationNumber(), request.gstin(), principal.tenantId()
        );
        jdbc.update(
            """
            UPDATE tenant_settings
            SET time_zone = ?, currency = ?, invoice_prefix = ?, order_prefix = ?,
                report_header = ?, report_footer = ?, report_signatory = ?,
                report_logo_url = ?, updated_at = CURRENT_TIMESTAMP
            WHERE tenant_id = ?
            """,
            request.timeZone(), request.currency(), request.invoicePrefix(), request.orderPrefix(),
            request.reportHeader(), request.reportFooter(), request.reportSignatory(),
            request.reportLogoUrl(), principal.tenantId()
        );
        return Map.of("updated", true);
    }

    @GetMapping("/audit-logs")
    @PreAuthorize("hasAnyRole('LABORATORY_OWNER','LABORATORY_ADMINISTRATOR','BRANCH_MANAGER','ACCOUNTANT')")
    public List<Map<String, Object>> auditLogs(@AuthenticationPrincipal LabCarePrincipal principal) {
        return jdbc.queryForList(
            """
            SELECT id, action, entity_type, entity_id, ip_address, details, created_at
            FROM audit_logs
            WHERE tenant_id = ? OR tenant_id IS NULL
            ORDER BY created_at DESC
            LIMIT 250
            """,
            principal.tenantId()
        );
    }

    @GetMapping("/branches")
    @PreAuthorize("hasAnyRole('LABORATORY_OWNER','LABORATORY_ADMINISTRATOR','BRANCH_MANAGER')")
    public List<Map<String, Object>> branches(@AuthenticationPrincipal LabCarePrincipal principal) {
        return jdbc.queryForList(
            "SELECT id, name, code, address, phone, email, active FROM branches WHERE tenant_id = ? AND deleted_at IS NULL ORDER BY name",
            principal.tenantId()
        );
    }

    @PostMapping("/branches")
    @PreAuthorize("hasAnyRole('LABORATORY_OWNER','LABORATORY_ADMINISTRATOR','BRANCH_MANAGER')")
    public Map<String, Object> createBranch(
        @AuthenticationPrincipal LabCarePrincipal principal,
        @Valid @RequestBody BranchRequest request
    ) {
        UUID id = jdbc.queryForObject(
            "INSERT INTO branches(tenant_id, name, code, address, phone, email) VALUES (?, ?, upper(?), ?, ?, ?) RETURNING id",
            UUID.class, principal.tenantId(), request.name(), request.code(), request.address(), request.phone(), request.email()
        );
        return Map.of("id", id.toString());
    }

    @GetMapping("/staff")
    @PreAuthorize("hasAnyRole('LABORATORY_OWNER','LABORATORY_ADMINISTRATOR','BRANCH_MANAGER')")
    public List<Map<String, Object>> staff(@AuthenticationPrincipal LabCarePrincipal principal) {
        return jdbc.queryForList(
            """
            SELECT u.id, u.full_name, u.email, u.phone, u.active, r.name AS role,
                   b.id AS branch_id, b.name AS branch_name
            FROM users u
            JOIN user_memberships m ON m.user_id = u.id
            JOIN roles r ON r.id = m.role_id
            LEFT JOIN branches b ON b.id = m.branch_id
            WHERE m.tenant_id = ? AND u.deleted_at IS NULL
            ORDER BY u.full_name
            """,
            principal.tenantId()
        );
    }

    @PostMapping("/staff")
    @PreAuthorize("hasAnyRole('LABORATORY_OWNER','LABORATORY_ADMINISTRATOR')")
    @Transactional
    public Map<String, Object> createStaff(
        @AuthenticationPrincipal LabCarePrincipal principal,
        @Valid @RequestBody StaffRequest request
    ) {
        if (request.password().length() < 12) {
            throw new IllegalArgumentException("Staff password must be at least 12 characters");
        }
        if (!List.of(
            "Laboratory Administrator",
            "Branch Manager",
            "Receptionist",
            "Billing Executive",
            "Phlebotomist",
            "Laboratory Technician",
            "Pathologist",
            "Report Approver",
            "Accountant"
        ).contains(request.role())) {
            throw new IllegalArgumentException("Unknown laboratory role");
        }
        UUID roleId = jdbc.queryForObject("SELECT id FROM roles WHERE name = ?", UUID.class, request.role());
        UUID userId = jdbc.queryForObject(
            "INSERT INTO users(email, password_hash, full_name, phone) VALUES (?, ?, ?, ?) RETURNING id",
            UUID.class,
            request.email().trim().toLowerCase(), passwordEncoder.encode(request.password()),
            request.fullName().trim(), request.phone()
        );
        jdbc.update(
            "INSERT INTO user_memberships(user_id, tenant_id, branch_id, role_id) VALUES (?, ?, ?, ?)",
            userId, principal.tenantId(), request.branchId(), roleId
        );
        return Map.of("id", userId.toString());
    }

    @PatchMapping("/staff/{userId}/disable")
    @PreAuthorize("hasAnyRole('LABORATORY_OWNER','LABORATORY_ADMINISTRATOR')")
    public Map<String, Object> disableStaff(
        @AuthenticationPrincipal LabCarePrincipal principal,
        @PathVariable UUID userId
    ) {
        int updated = jdbc.update(
            """
            UPDATE users u
            SET active = false, updated_at = CURRENT_TIMESTAMP
            WHERE u.id = ?
              AND EXISTS (
                  SELECT 1 FROM user_memberships m
                  WHERE m.user_id = u.id AND m.tenant_id = ? AND m.active = true
              )
            """,
            userId, principal.tenantId()
        );
        if (updated == 0) throw new jakarta.persistence.EntityNotFoundException("Staff account not found");
        jdbc.update(
            "UPDATE refresh_tokens SET revoked_at = COALESCE(revoked_at, CURRENT_TIMESTAMP) WHERE user_id = ?",
            userId
        );
        return Map.of("active", false);
    }
}
