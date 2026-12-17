package com.volna.labcare.api;

import com.volna.labcare.security.LabCarePrincipal;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Positive;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/subscriptions")
public class SubscriptionController {

    private final JdbcTemplate jdbc;

    public SubscriptionController(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public record PlanRequest(
        @NotBlank String name, @NotBlank String code,
        @Positive BigDecimal monthlyPrice, @Positive BigDecimal annualPrice
    ) {}

    public record SubscribeRequest(UUID planId, @NotBlank String billingCycle, String providerReference) {}

    @GetMapping("/plans")
    public List<Map<String, Object>> plans(@AuthenticationPrincipal LabCarePrincipal principal) {
        return jdbc.queryForList(
            "SELECT id, name, code, monthly_price, annual_price, limits_json, active FROM subscription_plans WHERE active = true ORDER BY monthly_price"
        );
    }

    @PostMapping("/plans")
    public Map<String, Object> createPlan(@Valid @RequestBody PlanRequest request) {
        UUID id = jdbc.queryForObject(
            "INSERT INTO subscription_plans(name, code, monthly_price, annual_price) VALUES (?, upper(?), ?, ?) RETURNING id",
            UUID.class, request.name(), request.code(), request.monthlyPrice(), request.annualPrice()
        );
        return Map.of("id", id.toString());
    }

    @PostMapping
    @Transactional
    public Map<String, Object> subscribe(
        @AuthenticationPrincipal LabCarePrincipal principal,
        @Valid @RequestBody SubscribeRequest request
    ) {
        Map<String, Object> plan = jdbc.queryForMap(
            "SELECT id, monthly_price, annual_price FROM subscription_plans WHERE id = ? AND active = true",
            request.planId()
        );
        BigDecimal amount = "ANNUAL".equalsIgnoreCase(request.billingCycle())
            ? (BigDecimal) plan.get("annual_price")
            : (BigDecimal) plan.get("monthly_price");
        java.sql.Timestamp starts = java.sql.Timestamp.from(Instant.now());
        java.sql.Timestamp ends = java.sql.Timestamp.from(
            Instant.now().plus("ANNUAL".equalsIgnoreCase(request.billingCycle()) ? 365 : 30, ChronoUnit.DAYS)
        );
        UUID subscriptionId = jdbc.queryForObject(
            """
            INSERT INTO subscriptions(tenant_id, plan_id, status, billing_cycle, starts_at, ends_at)
            VALUES (?, ?, 'ACTIVE', upper(?), ?, ?)
            ON CONFLICT (tenant_id) DO UPDATE SET plan_id = EXCLUDED.plan_id, status = 'ACTIVE',
                billing_cycle = EXCLUDED.billing_cycle, starts_at = EXCLUDED.starts_at, ends_at = EXCLUDED.ends_at,
                cancelled_at = NULL
            RETURNING id
            """,
            UUID.class, principal.tenantId(), request.planId(), request.billingCycle(), starts, ends
        );
        jdbc.update(
            "INSERT INTO subscription_transactions(tenant_id, subscription_id, amount, status, provider_reference) VALUES (?, ?, ?, 'COMPLETED', ?)",
            principal.tenantId(), subscriptionId, amount, request.providerReference()
        );
        return Map.of("subscriptionId", subscriptionId.toString(), "status", "ACTIVE", "amount", amount);
    }

    @GetMapping
    public List<Map<String, Object>> current(@AuthenticationPrincipal LabCarePrincipal principal) {
        return jdbc.queryForList(
            """
            SELECT s.id, s.status, s.billing_cycle, s.starts_at, s.ends_at, p.name AS plan_name
            FROM subscriptions s JOIN subscription_plans p ON p.id = s.plan_id
            WHERE s.tenant_id = ?
            """,
            principal.tenantId()
        );
    }
}
