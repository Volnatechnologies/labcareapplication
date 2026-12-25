package com.volna.labcare.api;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.volna.labcare.security.LabCarePrincipal;
import jakarta.persistence.EntityNotFoundException;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Positive;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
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

    private static final List<String> ADMIN_ROLES = List.of(
        "Laboratory Owner", "Laboratory Administrator", "SaaS Super Admin", "SaaS Finance Admin"
    );

    private final JdbcTemplate jdbc;
    private final ObjectMapper objectMapper = new ObjectMapper();
    private final String signingSecret;

    public SubscriptionController(
        JdbcTemplate jdbc,
        @Value("${labcare.licensing.secret:volna-labcare-local-dev-signing-secret}") String signingSecret
    ) {
        this.jdbc = jdbc;
        this.signingSecret = signingSecret;
    }

    public record PlanRequest(
        @NotBlank String name,
        @NotBlank String code,
        @Positive BigDecimal monthlyPrice,
        @Positive BigDecimal annualPrice
    ) {}

    public record SubscribeRequest(UUID planId, @NotBlank String billingCycle, String providerReference) {}

    public record CheckoutRequest(String planCode, UUID planId) {}

    public record VerifyPaymentRequest(
        @NotBlank String providerOrderId,
        @NotBlank String planCode,
        Long amountPaise,
        @NotBlank String currency,
        @NotBlank String paymentStatus,
        String signature,
        String idempotencyKey,
        String providerReference
    ) {}

    public record IssueLicenseRequest(
        @NotBlank String planCode,
        @NotBlank String installationId
    ) {}

    public record VerifyLicenseRequest(
        @NotBlank String licenseKey,
        @NotBlank String installationId
    ) {}

    @GetMapping("/plans")
    public List<?> plans(@AuthenticationPrincipal LabCarePrincipal principal) {
        return jdbc.queryForList(
            """
            SELECT id, name, code, monthly_price, annual_price,
                   COALESCE(price_paise, CAST(ROUND(annual_price * 100) AS BIGINT)) AS price_paise,
                   duration_months, description, sort_order, limits_json, active
            FROM subscription_plans
            WHERE active = true
            ORDER BY sort_order ASC, monthly_price ASC
            """
        );
    }

    @PostMapping("/plans")
    public Map<String, Object> createPlan(
        @AuthenticationPrincipal LabCarePrincipal principal,
        @Valid @RequestBody PlanRequest request
    ) {
        requireAdmin(principal);
        long pricePaise = request.annualPrice().multiply(BigDecimal.valueOf(100)).longValue();
        UUID id = jdbc.queryForObject(
            """
            INSERT INTO subscription_plans(name, code, monthly_price, annual_price, price_paise)
            VALUES (?, upper(?), ?, ?, ?)
            RETURNING id
            """,
            UUID.class, request.name(), request.code(), request.monthlyPrice(), request.annualPrice(), pricePaise
        );
        return Map.of("id", id.toString());
    }

    @GetMapping
    public List<?> current(@AuthenticationPrincipal LabCarePrincipal principal) {
        return jdbc.queryForList(
            """
            SELECT s.id, s.plan_id, s.status, s.billing_cycle, s.starts_at, s.ends_at,
                   s.activated_at, s.entitlement_status,
                   COALESCE(s.plan_code, p.code) AS plan_code,
                   p.name AS plan_name,
                   COALESCE(p.price_paise, CAST(ROUND(p.annual_price * 100) AS BIGINT)) AS price_paise,
                   p.duration_months,
                   (s.ends_at IS NULL AND COALESCE(s.plan_code, p.code) = 'LIFETIME') AS is_lifetime,
                   (s.ends_at IS NOT NULL AND s.ends_at < CURRENT_TIMESTAMP) AS is_expired
            FROM subscriptions s
            JOIN subscription_plans p ON p.id = s.plan_id
            WHERE s.tenant_id = ?
            """,
            principal.tenantId()
        );
    }

    @GetMapping("/overview")
    public Map<String, Object> overview(@AuthenticationPrincipal LabCarePrincipal principal) {
        var currentList = jdbc.queryForList(
            """
            SELECT s.id, s.plan_id, s.status, s.billing_cycle, s.starts_at, s.ends_at,
                   s.activated_at, s.entitlement_status,
                   COALESCE(s.plan_code, p.code) AS plan_code,
                   p.name AS plan_name,
                   COALESCE(p.price_paise, CAST(ROUND(p.annual_price * 100) AS BIGINT)) AS price_paise,
                   p.duration_months,
                   (s.ends_at IS NULL AND COALESCE(s.plan_code, p.code) = 'LIFETIME') AS is_lifetime,
                   (s.ends_at IS NOT NULL AND s.ends_at < CURRENT_TIMESTAMP) AS is_expired
            FROM subscriptions s
            JOIN subscription_plans p ON p.id = s.plan_id
            WHERE s.tenant_id = ?
            """,
            principal.tenantId()
        );
        var planList = plans(principal);
        var transactions = jdbc.queryForList(
            """
            SELECT id, amount, amount_paise, currency, status, provider,
                   provider_order_id, provider_reference, idempotency_key,
                   verified_at, created_at
            FROM subscription_transactions
            WHERE tenant_id = ?
            ORDER BY created_at DESC
            LIMIT 25
            """,
            principal.tenantId()
        );
        var licenses = jdbc.queryForList(
            """
            SELECT id, plan_code, license_key, installation_id, issued_at, expires_at, status
            FROM license_entitlements
            WHERE tenant_id = ?
            ORDER BY created_at DESC
            LIMIT 10
            """,
            principal.tenantId()
        );

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("current", currentList.isEmpty() ? null : currentList.get(0));
        result.put("plans", planList);
        result.put("transactions", transactions);
        result.put("licenses", licenses);
        result.put("canManage", ADMIN_ROLES.contains(principal.role()));
        result.put("paymentGatewayMode", "STUB_PENDING_CREDENTIALS");
        result.put("readOnlyClinicalAccessGuaranteed", true);
        return result;
    }

    @PostMapping("/checkout")
    @Transactional
    public Map<String, Object> createCheckout(
        @AuthenticationPrincipal LabCarePrincipal principal,
        @RequestBody CheckoutRequest request
    ) throws Exception {
        requireAdmin(principal);
        Map<String, Object> plan = resolvePlan(request.planCode(), request.planId());
        UUID planId = (UUID) plan.get("id");
        String planCode = String.valueOf(plan.get("code"));
        String planName = String.valueOf(plan.get("name"));
        long amountPaise = ((Number) plan.get("price_paise")).longValue();
        BigDecimal amountInr = BigDecimal.valueOf(amountPaise, 2);

        UUID subscriptionId = ensureSubscriptionShell(principal.tenantId(), planId, planCode);
        String providerOrderId = "ORD-SUB-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase();
        String signaturePayload = providerOrderId + "|" + planCode + "|" + amountPaise + "|INR";
        String expectedSignature = hmacSha256(signaturePayload);

        UUID txId = jdbc.queryForObject(
            """
            INSERT INTO subscription_transactions(
                tenant_id, subscription_id, amount, amount_paise, currency,
                status, provider, provider_order_id, metadata
            ) VALUES (?, ?, ?, ?, 'INR', 'PENDING', 'PAYMENT_ADAPTER_STUB', ?, CAST(? AS jsonb))
            RETURNING id
            """,
            UUID.class,
            principal.tenantId(),
            subscriptionId,
            amountInr,
            amountPaise,
            providerOrderId,
            objectMapper.writeValueAsString(Map.of(
                "planCode", planCode,
                "planName", planName,
                "mode", "STUB_PENDING_CREDENTIALS"
            ))
        );

        Map<String, Object> response = new LinkedHashMap<>();
        response.put("transactionId", txId.toString());
        response.put("providerOrderId", providerOrderId);
        response.put("planCode", planCode);
        response.put("planName", planName);
        response.put("amountPaise", amountPaise);
        response.put("amountInr", amountInr);
        response.put("currency", "INR");
        response.put("status", "PENDING");
        response.put("mode", "STUB_PENDING_CREDENTIALS");
        response.put("testSignature", expectedSignature);
        return response;
    }

    @PostMapping("/verify")
    @Transactional
    public Map<String, Object> verifyPayment(
        @AuthenticationPrincipal LabCarePrincipal principal,
        @Valid @RequestBody VerifyPaymentRequest request
    ) throws Exception {
        requireAdmin(principal);
        String idempotencyKey = blankToNull(request.idempotencyKey());
        if (idempotencyKey != null) {
            var existing = jdbc.queryForList(
                """
                SELECT id, subscription_id, status, provider_order_id, amount_paise
                FROM subscription_transactions
                WHERE tenant_id = ? AND idempotency_key = ?
                """,
                principal.tenantId(), idempotencyKey
            );
            if (!existing.isEmpty()) {
                var row = existing.get(0);
                Map<String, Object> dedup = new LinkedHashMap<>();
                dedup.put("deduplicated", true);
                dedup.put("transactionId", row.get("id").toString());
                dedup.put("subscriptionId", row.get("subscription_id").toString());
                dedup.put("status", row.get("status"));
                return dedup;
            }
        }

        var txRows = jdbc.queryForList(
            """
            SELECT id, subscription_id, amount_paise, currency, status
            FROM subscription_transactions
            WHERE tenant_id = ? AND provider_order_id = ?
            """,
            principal.tenantId(), request.providerOrderId().trim()
        );
        if (txRows.isEmpty()) {
            throw new EntityNotFoundException("Subscription checkout order not found");
        }
        var tx = txRows.get(0);
        UUID txId = (UUID) tx.get("id");
        String currentTxStatus = String.valueOf(tx.get("status"));

        if ("COMPLETED".equals(currentTxStatus)) {
            Map<String, Object> alreadyDone = new LinkedHashMap<>();
            alreadyDone.put("deduplicated", true);
            alreadyDone.put("transactionId", txId.toString());
            alreadyDone.put("subscriptionId", tx.get("subscription_id").toString());
            alreadyDone.put("status", "COMPLETED");
            return alreadyDone;
        }

        String paymentStatus = request.paymentStatus().trim().toUpperCase();
        if (List.of("FAILED", "CANCELLED").contains(paymentStatus)) {
            jdbc.update(
                """
                UPDATE subscription_transactions
                SET status = ?, idempotency_key = COALESCE(idempotency_key, ?),
                    provider_reference = COALESCE(?, provider_reference)
                WHERE id = ? AND tenant_id = ?
                """,
                paymentStatus, idempotencyKey, blankToNull(request.providerReference()), txId, principal.tenantId()
            );
            return Map.of(
                "deduplicated", false,
                "transactionId", txId.toString(),
                "status", paymentStatus,
                "activated", false
            );
        }

        if (!"INR".equalsIgnoreCase(request.currency().trim())) {
            throw new IllegalArgumentException("Currency mismatch: only INR is supported");
        }
        long expectedPaise = ((Number) tx.get("amount_paise")).longValue();
        if (request.amountPaise() == null || request.amountPaise() != expectedPaise) {
            throw new IllegalArgumentException("Payment amount does not match the authoritative plan price");
        }

        String normalizedCode = request.planCode().trim().toUpperCase();
        String expectedSignature = hmacSha256(
            request.providerOrderId().trim() + "|" + normalizedCode + "|" + expectedPaise + "|INR"
        );
        String suppliedSignature = blankToNull(request.signature());
        if (suppliedSignature == null || !MessageDigest.isEqual(
            expectedSignature.getBytes(StandardCharsets.UTF_8),
            suppliedSignature.getBytes(StandardCharsets.UTF_8)
        )) {
            throw new IllegalArgumentException("Invalid payment verification signature");
        }

        Map<String, Object> plan = resolvePlan(normalizedCode, null);
        UUID planId = (UUID) plan.get("id");
        ZonedDateTime activatedAt = ZonedDateTime.now(ZoneOffset.UTC);
        Timestamp startsTs = Timestamp.from(activatedAt.toInstant());
        Timestamp endsTs = calculateExpiry(normalizedCode, plan.get("duration_months"), activatedAt);

        UUID subscriptionId = jdbc.queryForObject(
            """
            INSERT INTO subscriptions(
                tenant_id, plan_id, plan_code, status, entitlement_status,
                billing_cycle, starts_at, activated_at, ends_at, cancelled_at, updated_at
            ) VALUES (?, ?, ?, 'ACTIVE', 'ACTIVE', ?, ?, ?, ?, NULL, CURRENT_TIMESTAMP)
            ON CONFLICT (tenant_id) DO UPDATE SET
                plan_id = EXCLUDED.plan_id,
                plan_code = EXCLUDED.plan_code,
                status = 'ACTIVE',
                entitlement_status = 'ACTIVE',
                billing_cycle = EXCLUDED.billing_cycle,
                starts_at = EXCLUDED.starts_at,
                activated_at = EXCLUDED.activated_at,
                ends_at = EXCLUDED.ends_at,
                cancelled_at = NULL,
                updated_at = CURRENT_TIMESTAMP
            RETURNING id
            """,
            UUID.class,
            principal.tenantId(), planId, normalizedCode, normalizedCode, startsTs, startsTs, endsTs
        );

        jdbc.update(
            """
            UPDATE subscription_transactions
            SET status = 'COMPLETED',
                subscription_id = ?,
                idempotency_key = COALESCE(idempotency_key, ?),
                provider_reference = COALESCE(?, provider_reference),
                verified_at = CURRENT_TIMESTAMP
            WHERE id = ? AND tenant_id = ?
            """,
            subscriptionId, idempotencyKey, blankToNull(request.providerReference()), txId, principal.tenantId()
        );

        jdbc.update(
            """
            INSERT INTO audit_logs(tenant_id, user_id, action, entity_type, entity_id, details)
            VALUES (?, ?, 'SUBSCRIPTION_ACTIVATED', 'SUBSCRIPTION', ?, CAST(? AS jsonb))
            """,
            principal.tenantId(), principal.userId(), subscriptionId,
            objectMapper.writeValueAsString(Map.of(
                "planCode", normalizedCode,
                "amountPaise", expectedPaise,
                "providerOrderId", request.providerOrderId().trim()
            ))
        );

        Map<String, Object> response = new LinkedHashMap<>();
        response.put("deduplicated", false);
        response.put("activated", true);
        response.put("subscriptionId", subscriptionId.toString());
        response.put("transactionId", txId.toString());
        response.put("planCode", normalizedCode);
        response.put("status", "ACTIVE");
        response.put("activatedAt", startsTs.toInstant().toString());
        response.put("endsAt", endsTs == null ? null : endsTs.toInstant().toString());
        return response;
    }

    @PostMapping
    @Transactional
    public Map<String, Object> subscribe(
        @AuthenticationPrincipal LabCarePrincipal principal,
        @Valid @RequestBody SubscribeRequest request
    ) {
        requireAdmin(principal);
        Map<String, Object> plan = resolvePlan(null, request.planId());
        String planCode = String.valueOf(plan.get("code"));
        long amountPaise = ((Number) plan.get("price_paise")).longValue();
        BigDecimal amount = BigDecimal.valueOf(amountPaise, 2);

        ZonedDateTime now = ZonedDateTime.now(ZoneOffset.UTC);
        Timestamp starts = Timestamp.from(now.toInstant());
        Timestamp ends = calculateExpiry(planCode, plan.get("duration_months"), now);

        UUID subscriptionId = jdbc.queryForObject(
            """
            INSERT INTO subscriptions(
                tenant_id, plan_id, plan_code, status, entitlement_status,
                billing_cycle, starts_at, activated_at, ends_at, cancelled_at, updated_at
            ) VALUES (?, ?, ?, 'ACTIVE', 'ACTIVE', upper(?), ?, ?, ?, NULL, CURRENT_TIMESTAMP)
            ON CONFLICT (tenant_id) DO UPDATE SET
                plan_id = EXCLUDED.plan_id,
                plan_code = EXCLUDED.plan_code,
                status = 'ACTIVE',
                entitlement_status = 'ACTIVE',
                billing_cycle = EXCLUDED.billing_cycle,
                starts_at = EXCLUDED.starts_at,
                activated_at = EXCLUDED.activated_at,
                ends_at = EXCLUDED.ends_at,
                cancelled_at = NULL,
                updated_at = CURRENT_TIMESTAMP
            RETURNING id
            """,
            UUID.class,
            principal.tenantId(), request.planId(), planCode, request.billingCycle(), starts, starts, ends
        );
        jdbc.update(
            """
            INSERT INTO subscription_transactions(
                tenant_id, subscription_id, amount, amount_paise, currency,
                status, provider, provider_reference, verified_at
            ) VALUES (?, ?, ?, ?, 'INR', 'COMPLETED', 'DIRECT_LEGACY', ?, CURRENT_TIMESTAMP)
            """,
            principal.tenantId(), subscriptionId, amount, amountPaise, request.providerReference()
        );
        return Map.of("subscriptionId", subscriptionId.toString(), "status", "ACTIVE", "amount", amount);
    }

    @PostMapping("/licenses/issue")
    @Transactional
    public Map<String, Object> issueOfflineLicense(
        @AuthenticationPrincipal LabCarePrincipal principal,
        @Valid @RequestBody IssueLicenseRequest request
    ) throws Exception {
        requireAdmin(principal);
        String planCode = request.planCode().trim().toUpperCase();
        Map<String, Object> plan = resolvePlan(planCode, null);
        String installationId = request.installationId().trim();

        ZonedDateTime issuedAt = ZonedDateTime.now(ZoneOffset.UTC);
        Timestamp expiresTs = calculateExpiry(planCode, plan.get("duration_months"), issuedAt);
        String expiryToken = expiresTs == null ? "LIFETIME" : expiresTs.toInstant().toString();
        String body = principal.tenantId() + "|" + planCode + "|" + installationId + "|" + expiryToken;
        String signature = hmacSha256(body);
        String licenseKey = "VLC-" + planCode + "-" + signature.substring(0, 16).toUpperCase();

        UUID id = jdbc.queryForObject(
            """
            INSERT INTO license_entitlements(
                tenant_id, plan_code, license_key, installation_id,
                issued_at, expires_at, status, signature, payload
            ) VALUES (?, ?, ?, ?, CURRENT_TIMESTAMP, ?, 'ACTIVE', ?, CAST(? AS jsonb))
            RETURNING id
            """,
            UUID.class,
            principal.tenantId(), planCode, licenseKey, installationId,
            expiresTs, signature,
            objectMapper.writeValueAsString(Map.of(
                "tenantId", principal.tenantId().toString(),
                "planCode", planCode,
                "installationId", installationId,
                "expiry", expiryToken
            ))
        );

        Map<String, Object> response = new LinkedHashMap<>();
        response.put("id", id.toString());
        response.put("planCode", planCode);
        response.put("installationId", installationId);
        response.put("licenseKey", licenseKey);
        response.put("expiresAt", expiresTs == null ? null : expiresTs.toInstant().toString());
        response.put("status", "ACTIVE");
        return response;
    }

    @PostMapping("/licenses/verify")
    public Map<String, Object> verifyOfflineLicense(
        @AuthenticationPrincipal LabCarePrincipal principal,
        @Valid @RequestBody VerifyLicenseRequest request
    ) {
        var rows = jdbc.queryForList(
            """
            SELECT id, plan_code, installation_id, expires_at, status, signature
            FROM license_entitlements
            WHERE tenant_id = ? AND license_key = ?
            """,
            principal.tenantId(), request.licenseKey().trim()
        );
        if (rows.isEmpty()) {
            return Map.of("valid", false, "reason", "License key not found for this laboratory");
        }
        var row = rows.get(0);
        String boundInstall = String.valueOf(row.get("installation_id"));
        if (!boundInstall.equals(request.installationId().trim())) {
            return Map.of("valid", false, "reason", "License is bound to a different installation ID");
        }
        Timestamp expiresAt = (Timestamp) row.get("expires_at");
        String expiryToken = expiresAt == null ? "LIFETIME" : expiresAt.toInstant().toString();
        String planCode = String.valueOf(row.get("plan_code"));
        String expectedSig = hmacSha256(
            principal.tenantId() + "|" + planCode + "|" + boundInstall + "|" + expiryToken
        );
        boolean sigMatch = MessageDigest.isEqual(
            expectedSig.getBytes(StandardCharsets.UTF_8),
            String.valueOf(row.get("signature")).getBytes(StandardCharsets.UTF_8)
        );
        if (!sigMatch) {
            return Map.of("valid", false, "reason", "License signature verification failed");
        }
        boolean expired = expiresAt != null && expiresAt.toInstant().isBefore(Instant.now());
        Map<String, Object> response = new LinkedHashMap<>();
        response.put("valid", !expired && "ACTIVE".equals(row.get("status")));
        response.put("expired", expired);
        response.put("planCode", planCode);
        response.put("expiresAt", expiresAt == null ? null : expiresAt.toInstant().toString());
        response.put("readOnlyClinicalRecordsPreserved", true);
        if (expired) {
            response.put("reason", "License expired. Existing clinical records and exports remain accessible.");
        }
        return response;
    }

    public static Timestamp calculateExpiry(String planCode, Object durationMonthsObj, ZonedDateTime activatedAt) {
        if ("LIFETIME".equalsIgnoreCase(planCode)) {
            return null;
        }
        if ("THREE_YEAR".equalsIgnoreCase(planCode)) {
            return Timestamp.from(activatedAt.plusYears(3).toInstant());
        }
        if ("YEARLY".equalsIgnoreCase(planCode)) {
            return Timestamp.from(activatedAt.plusYears(1).toInstant());
        }
        if (durationMonthsObj instanceof Number n) {
            int months = n.intValue();
            if (months % 12 == 0) {
                return Timestamp.from(activatedAt.plusYears(months / 12).toInstant());
            }
            return Timestamp.from(activatedAt.plusMonths(months).toInstant());
        }
        return Timestamp.from(activatedAt.plusYears(1).toInstant());
    }

    private Map<String, Object> resolvePlan(String planCode, UUID planId) {
        if (planCode != null && !planCode.isBlank()) {
            var rows = jdbc.queryForList(
                """
                SELECT id, name, code,
                       COALESCE(price_paise, CAST(ROUND(annual_price * 100) AS BIGINT)) AS price_paise,
                       duration_months
                FROM subscription_plans
                WHERE upper(code) = upper(?) AND active = true
                """,
                planCode.trim()
            );
            if (!rows.isEmpty()) return rows.get(0);
        }
        if (planId != null) {
            var rows = jdbc.queryForList(
                """
                SELECT id, name, code,
                       COALESCE(price_paise, CAST(ROUND(annual_price * 100) AS BIGINT)) AS price_paise,
                       duration_months
                FROM subscription_plans
                WHERE id = ? AND active = true
                """,
                planId
            );
            if (!rows.isEmpty()) return rows.get(0);
        }
        throw new EntityNotFoundException("Selected subscription plan is not available");
    }

    private UUID ensureSubscriptionShell(UUID tenantId, UUID planId, String planCode) {
        var existing = jdbc.queryForList(
            "SELECT id FROM subscriptions WHERE tenant_id = ?",
            tenantId
        );
        if (!existing.isEmpty()) {
            return (UUID) existing.get(0).get("id");
        }
        return jdbc.queryForObject(
            """
            INSERT INTO subscriptions(tenant_id, plan_id, plan_code, status, entitlement_status, billing_cycle, starts_at)
            VALUES (?, ?, ?, 'PENDING', 'PENDING', ?, CURRENT_TIMESTAMP)
            RETURNING id
            """,
            UUID.class, tenantId, planId, planCode, planCode
        );
    }

    private void requireAdmin(LabCarePrincipal principal) {
        if (!ADMIN_ROLES.contains(principal.role())) {
            throw new AccessDeniedException("Only an authorized laboratory administrator can manage subscriptions");
        }
    }

    private String hmacSha256(String data) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(signingSecret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            return HexFormat.of().formatHex(mac.doFinal(data.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception ex) {
            throw new IllegalStateException("Unable to sign subscription payload", ex);
        }
    }

    private static String blankToNull(String value) {
        return (value == null || value.isBlank()) ? null : value.trim();
    }
}