package com.volna.labcare.api;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/platform")
public class PlatformAdminController {

    private final JdbcTemplate jdbc;

    public PlatformAdminController(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @GetMapping("/tenants")
    public List<Map<String, Object>> tenants() {
        return jdbc.queryForList(
            "SELECT id, name, code, gstin, status, created_at FROM tenants WHERE deleted_at IS NULL ORDER BY created_at DESC"
        );
    }

    @PatchMapping("/tenants/{tenantId}/suspend")
    public Map<String, Object> suspend(@PathVariable UUID tenantId) {
        int updated = jdbc.update(
            "UPDATE tenants SET status = 'SUSPENDED', updated_at = CURRENT_TIMESTAMP WHERE id = ?",
            tenantId
        );
        if (updated == 0) throw new jakarta.persistence.EntityNotFoundException("Tenant not found");
        return Map.of("status", "SUSPENDED");
    }

    @GetMapping("/subscriptions")
    public List<Map<String, Object>> subscriptions() {
        return jdbc.queryForList(
            """
            SELECT t.id AS tenant_id, t.name AS tenant_name, s.status, s.billing_cycle, s.starts_at, s.ends_at,
                   p.name AS plan_name
            FROM tenants t
            LEFT JOIN subscriptions s ON s.tenant_id = t.id
            LEFT JOIN subscription_plans p ON p.id = s.plan_id
            WHERE t.deleted_at IS NULL
            ORDER BY t.name
            """
        );
    }

    @GetMapping("/support-tickets")
    public List<Map<String, Object>> supportTickets() {
        return jdbc.queryForList(
            "SELECT id, tenant_id, subject, status, priority, created_at FROM support_tickets ORDER BY created_at DESC"
        );
    }
}
