package com.volna.labcare.api;

import com.volna.labcare.security.LabCarePrincipal;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import java.math.BigDecimal;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/results")
public class ResultController {

    private final JdbcTemplate jdbc;

    public ResultController(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public record ParameterRequest(UUID parameterId, BigDecimal numericValue, String textualValue, String flag, String remark) {}
    public record ResultRequest(UUID orderItemId, UUID sampleId, @NotBlank String status, List<ParameterRequest> parameters, String comment) {}

    @GetMapping("/order-items/{orderItemId}")
    public List<Map<String, Object>> parameters(
        @AuthenticationPrincipal LabCarePrincipal principal,
        @PathVariable UUID orderItemId
    ) {
        return jdbc.queryForList(
            """
            SELECT tp.id, tp.name, tp.unit, tp.decimal_places, tp.sort_order,
                   rr.low_value, rr.high_value, rr.textual_range,
                   rp.numeric_value, rp.textual_value, rp.flag, rp.remark,
                   tr.professional_comment,
                   COALESCE(tr.status, 'NOT_STARTED') AS result_status
            FROM order_items oi
            JOIN tests t ON t.id = oi.test_id
            JOIN test_parameters tp ON tp.test_id = t.id
            JOIN test_orders o ON o.id = oi.order_id
            JOIN patients p ON p.id = o.patient_id
            LEFT JOIN LATERAL (
                SELECT r.low_value, r.high_value, r.textual_range
                FROM reference_ranges r
                WHERE r.parameter_id = tp.id
                  AND (r.sex IS NULL OR r.sex = p.sex)
                  AND (r.age_min_months IS NULL OR r.age_min_months <=
                      (EXTRACT(YEAR FROM age(CURRENT_DATE, p.date_of_birth)) * 12
                       + EXTRACT(MONTH FROM age(CURRENT_DATE, p.date_of_birth))))
                  AND (r.age_max_months IS NULL OR r.age_max_months >=
                      (EXTRACT(YEAR FROM age(CURRENT_DATE, p.date_of_birth)) * 12
                       + EXTRACT(MONTH FROM age(CURRENT_DATE, p.date_of_birth))))
                ORDER BY (r.sex IS NOT NULL) DESC, (r.age_min_months IS NOT NULL) DESC
                LIMIT 1
            ) rr ON true
            LEFT JOIN test_results tr ON tr.order_item_id = oi.id AND tr.tenant_id = o.tenant_id
            LEFT JOIN result_parameters rp ON rp.result_id = tr.id AND rp.parameter_id = tp.id
            WHERE oi.id = ? AND t.tenant_id = ?
            ORDER BY tp.sort_order
            """,
            orderItemId, principal.tenantId()
        );
    }

    @GetMapping("/worklist")
    public List<Map<String, Object>> worklist(@AuthenticationPrincipal LabCarePrincipal principal) {
        return jdbc.queryForList(
            """
            SELECT oi.id AS order_item_id, o.id AS order_id, o.order_number,
                   p.full_name AS patient_name, p.patient_number,
                   t.name AS test_name, s.id AS sample_id, s.barcode,
                   s.status AS sample_status, s.specimen_type,
                   tr.id AS result_id, tr.professional_comment,
                   COALESCE(tr.status, 'NOT_STARTED') AS result_status
            FROM order_items oi
            JOIN test_orders o ON o.id = oi.order_id
            JOIN patients p ON p.id = o.patient_id
            JOIN tests t ON t.id = oi.test_id
            LEFT JOIN test_results tr ON tr.order_item_id = oi.id AND tr.tenant_id = o.tenant_id
            LEFT JOIN LATERAL (
                SELECT sm.id, sm.barcode, sm.status, sm.specimen_type
                FROM samples sm
                WHERE sm.order_id = o.id AND sm.tenant_id = o.tenant_id
                ORDER BY sm.created_at DESC
                LIMIT 1
            ) s ON true
            WHERE o.tenant_id = ?
            ORDER BY o.created_at DESC, t.name
            LIMIT 200
            """,
            principal.tenantId()
        );
    }

    @PostMapping
    @Transactional
    public Map<String, Object> save(
        @AuthenticationPrincipal LabCarePrincipal principal,
        @Valid @RequestBody ResultRequest request
    ) {
        if (!List.of("DRAFT", "SUBMITTED").contains(request.status())) {
            throw new IllegalArgumentException("Invalid result status");
        }
        Map<String, Object> workItem = jdbc.queryForMap(
            """
            SELECT oi.id, oi.order_id, oi.test_id, s.status AS sample_status
            FROM order_items oi
            JOIN test_orders o ON o.id = oi.order_id
            JOIN tests t ON t.id = oi.test_id
            LEFT JOIN samples s ON s.id = ? AND s.order_id = o.id AND s.tenant_id = o.tenant_id
            WHERE oi.id = ? AND o.tenant_id = ? AND t.tenant_id = ?
            """,
            request.sampleId(), request.orderItemId(), principal.tenantId(), principal.tenantId()
        );
        if (workItem.get("sample_status") == null) {
            throw new IllegalArgumentException("Selected sample does not belong to this order");
        }
        if ("SUBMITTED".equals(request.status()) && !"RECEIVED".equals(workItem.get("sample_status"))) {
            throw new IllegalArgumentException("Only a sample received by the laboratory can be submitted");
        }
        List<UUID> expectedParameters = jdbc.queryForList(
            "SELECT id FROM test_parameters WHERE test_id = ? ORDER BY sort_order",
            UUID.class, workItem.get("test_id")
        );
        List<ParameterRequest> submittedParameters = request.parameters() == null ? List.of() : request.parameters();
        Set<UUID> suppliedIds = new HashSet<>();
        for (ParameterRequest parameter : submittedParameters) {
            if (parameter.parameterId() == null || !expectedParameters.contains(parameter.parameterId())) {
                throw new IllegalArgumentException("A result parameter does not belong to the selected test");
            }
            if (!suppliedIds.add(parameter.parameterId())) {
                throw new IllegalArgumentException("A result parameter was supplied more than once");
            }
            String textual = blankToNull(parameter.textualValue());
            if (parameter.numericValue() != null && textual != null) {
                throw new IllegalArgumentException("Enter either a numeric result or a text result, not both");
            }
        }
        if ("SUBMITTED".equals(request.status()) &&
            (expectedParameters.isEmpty() || suppliedIds.size() != expectedParameters.size() ||
                submittedParameters.stream().anyMatch(parameter ->
                    parameter.numericValue() == null && blankToNull(parameter.textualValue()) == null))) {
            throw new IllegalArgumentException("Enter a result for every configured test parameter before submission");
        }

        Map<UUID, Map<String, Object>> rangesByParameter = new HashMap<>();
        for (Map<String, Object> row : parameters(principal, request.orderItemId())) {
            Object id = row.get("id");
            if (id instanceof UUID uuid) {
                rangesByParameter.put(uuid, row);
            }
        }

        UUID existingId = jdbc.query(
            "SELECT id FROM test_results WHERE tenant_id = ? AND order_item_id = ?",
            rs -> rs.next() ? rs.getObject("id", UUID.class) : null,
            principal.tenantId(), request.orderItemId()
        );
        UUID resultId;
        if (existingId == null) {
            resultId = jdbc.queryForObject(
                """
                INSERT INTO test_results(tenant_id, order_item_id, sample_id, status, technician_id, professional_comment)
                VALUES (?, ?, ?, ?, ?, ?)
                RETURNING id
                """,
                UUID.class,
                principal.tenantId(), request.orderItemId(), request.sampleId(),
                request.status(), principal.userId(), blankToNull(request.comment())
            );
        } else {
            resultId = existingId;
            String existingStatus = jdbc.queryForObject(
                "SELECT status FROM test_results WHERE id = ? AND tenant_id = ?",
                String.class, resultId, principal.tenantId()
            );
            if ("AUTHORIZED".equals(existingStatus)) {
                throw new IllegalArgumentException("Authorized results cannot be overwritten");
            }
            jdbc.update(
                """
                UPDATE test_results
                SET sample_id = ?, status = ?, technician_id = ?, professional_comment = ?, updated_at = CURRENT_TIMESTAMP
                WHERE id = ? AND tenant_id = ?
                """,
                request.sampleId(), request.status(), principal.userId(), blankToNull(request.comment()),
                resultId, principal.tenantId()
            );
            jdbc.update("DELETE FROM result_parameters WHERE result_id = ?", resultId);
        }
        for (ParameterRequest parameter : submittedParameters) {
            String textual = blankToNull(parameter.textualValue());
            String manualFlag = blankToNull(parameter.flag());
            String resolvedFlag = manualFlag != null
                ? manualFlag.toUpperCase()
                : computeFlag(parameter.numericValue(), rangesByParameter.get(parameter.parameterId()));
            jdbc.update(
                """
                INSERT INTO result_parameters(result_id, parameter_id, numeric_value, textual_value, flag, remark)
                VALUES (?, ?, ?, ?, ?, ?)
                """,
                resultId, parameter.parameterId(), parameter.numericValue(),
                textual, resolvedFlag, blankToNull(parameter.remark())
            );
        }
        return Map.of("id", resultId.toString(), "status", request.status());
    }

    @PatchMapping("/{resultId}/review")
    @Transactional
    public Map<String, Object> review(
        @AuthenticationPrincipal LabCarePrincipal principal,
        @PathVariable UUID resultId,
        @RequestBody Map<String, String> request
    ) {
        String status = request.getOrDefault("status", "APPROVED");
        if (!List.of("APPROVED", "CORRECTION_REQUESTED").contains(status)) {
            throw new IllegalArgumentException("Invalid review status");
        }
        if (!List.of("Laboratory Owner", "Laboratory Administrator", "Pathologist", "Report Approver")
            .contains(principal.role())) {
            throw new org.springframework.security.access.AccessDeniedException("Only an authorized reviewer can review results");
        }
        Integer submitted = jdbc.queryForObject(
            "SELECT COUNT(*) FROM test_results WHERE id = ? AND tenant_id = ? AND status = 'SUBMITTED'",
            Integer.class, resultId, principal.tenantId()
        );
        if (submitted == null || submitted == 0) {
            throw new IllegalArgumentException("Only submitted results can be reviewed");
        }
        int updated = jdbc.update(
            "UPDATE test_results SET status = ?, reviewed_by = ?, professional_comment = COALESCE(?, professional_comment), updated_at = CURRENT_TIMESTAMP WHERE id = ? AND tenant_id = ?",
            status, principal.userId(), blankToNull(request.get("comment")), resultId, principal.tenantId()
        );
        if (updated == 0) throw new jakarta.persistence.EntityNotFoundException("Result not found");
        return Map.of("status", status);
    }

    @PatchMapping("/{resultId}/authorize")
    public Map<String, Object> authorize(
        @AuthenticationPrincipal LabCarePrincipal principal,
        @PathVariable UUID resultId
    ) {
        if (!List.of("Laboratory Owner", "Laboratory Administrator", "Pathologist", "Report Approver")
            .contains(principal.role())) {
            throw new org.springframework.security.access.AccessDeniedException("Only an authorized reviewer can authorize results");
        }
        Integer approved = jdbc.queryForObject(
            "SELECT COUNT(*) FROM test_results WHERE id = ? AND tenant_id = ? AND status = 'APPROVED'",
            Integer.class, resultId, principal.tenantId()
        );
        if (approved == null || approved == 0) {
            throw new IllegalArgumentException("Only approved results can be authorized");
        }
        int updated = jdbc.update(
            "UPDATE test_results SET status = 'AUTHORIZED', authorized_by = ?, updated_at = CURRENT_TIMESTAMP WHERE id = ? AND tenant_id = ?",
            principal.userId(), resultId, principal.tenantId()
        );
        if (updated == 0) throw new jakarta.persistence.EntityNotFoundException("Result not found");
        return Map.of("status", "AUTHORIZED");
    }

    private static String blankToNull(String value) {
        return (value == null || value.isBlank()) ? null : value.trim();
    }

    private static String computeFlag(BigDecimal numericValue, Map<String, Object> range) {
        if (numericValue == null || range == null) return null;
        BigDecimal low = toBigDecimal(range.get("low_value"));
        BigDecimal high = toBigDecimal(range.get("high_value"));
        if (low != null && numericValue.compareTo(low) < 0) return "LOW";
        if (high != null && numericValue.compareTo(high) > 0) return "HIGH";
        if (low != null || high != null) return "NORMAL";
        return null;
    }

    private static BigDecimal toBigDecimal(Object value) {
        if (value == null) return null;
        if (value instanceof BigDecimal decimal) return decimal;
        if (value instanceof Number number) return BigDecimal.valueOf(number.doubleValue());
        try {
            return new BigDecimal(String.valueOf(value).trim());
        } catch (NumberFormatException exception) {
            return null;
        }
    }
}