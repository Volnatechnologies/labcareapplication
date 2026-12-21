package com.volna.labcare.api;

import com.volna.labcare.security.LabCarePrincipal;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api")
public class LaboratoryWorkflowController {

    private final JdbcTemplate jdbc;

    public LaboratoryWorkflowController(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @PostMapping("/orders/{orderId}/samples")
    @Transactional
    public Map<String, Object> createSample(
        @AuthenticationPrincipal LabCarePrincipal principal,
        @PathVariable UUID orderId
    ) {
        Map<String, Object> order = jdbc.queryForMap(
            "SELECT id FROM test_orders WHERE id = ? AND tenant_id = ?",
            orderId, principal.tenantId()
        );
        String barcode = "BAR-" + orderId.toString().substring(0, 8).toUpperCase();
        UUID sampleId = jdbc.queryForObject(
            """
            INSERT INTO samples(tenant_id, branch_id, order_id, barcode, specimen_type)
            VALUES (?, ?, ?, ?, 'As specified')
            ON CONFLICT (barcode) DO UPDATE SET updated_at = CURRENT_TIMESTAMP
            RETURNING id
            """,
            UUID.class,
            principal.tenantId(), principal.branchId(), order.get("id"), barcode
        );
        jdbc.update(
            "UPDATE test_orders SET status = 'COLLECTION_PENDING', updated_at = CURRENT_TIMESTAMP WHERE id = ?",
            orderId
        );
        return Map.of("sampleId", sampleId.toString(), "barcode", barcode);
    }

    @PatchMapping("/samples/{sampleId}/collect")
    public Map<String, Object> collect(
        @AuthenticationPrincipal LabCarePrincipal principal,
        @PathVariable UUID sampleId
    ) {
        Map<String, Object> sample = jdbc.queryForMap(
            "SELECT status FROM samples WHERE id = ? AND tenant_id = ?",
            sampleId, principal.tenantId()
        );
        if (!List.of("PENDING", "COLLECTION_PENDING", "AWAITING_COLLECTION").contains(sample.get("status"))) {
            throw new IllegalArgumentException("Only a pending sample can be marked collected");
        }
        int updated = jdbc.update(
            """
            UPDATE samples SET status = 'COLLECTED', collected_at = CURRENT_TIMESTAMP,
                              collected_by = ?, updated_at = CURRENT_TIMESTAMP
            WHERE id = ? AND tenant_id = ?
            """,
            principal.userId(), sampleId, principal.tenantId()
        );
        if (updated == 0) throw new jakarta.persistence.EntityNotFoundException("Sample not found");
        jdbc.update(
            "INSERT INTO sample_events(tenant_id, sample_id, status, actor_id) VALUES (?, ?, 'COLLECTED', ?)",
            principal.tenantId(), sampleId, principal.userId()
        );
        return Map.of("status", "COLLECTED");
    }

    @PatchMapping("/samples/{sampleId}/receive")
    public Map<String, Object> receive(
        @AuthenticationPrincipal LabCarePrincipal principal,
        @PathVariable UUID sampleId
    ) {
        Map<String, Object> sample = jdbc.queryForMap(
            "SELECT status FROM samples WHERE id = ? AND tenant_id = ?",
            sampleId, principal.tenantId()
        );
        if (!"COLLECTED".equals(sample.get("status"))) {
            throw new IllegalArgumentException("The sample must be collected before it can be received");
        }
        int updated = jdbc.update(
            """
            UPDATE samples SET status = 'RECEIVED', received_at = CURRENT_TIMESTAMP,
                              updated_at = CURRENT_TIMESTAMP
            WHERE id = ? AND tenant_id = ?
            """,
            sampleId, principal.tenantId()
        );
        if (updated == 0) throw new jakarta.persistence.EntityNotFoundException("Sample not found");
        jdbc.update(
            "INSERT INTO sample_events(tenant_id, sample_id, status, actor_id) VALUES (?, ?, 'RECEIVED', ?)",
            principal.tenantId(), sampleId, principal.userId()
        );
        return Map.of("status", "RECEIVED");
    }

    @GetMapping("/samples")
    public List<Map<String, Object>> samples(@AuthenticationPrincipal LabCarePrincipal principal) {
        return jdbc.queryForList(
            """
            SELECT s.id, s.barcode, s.specimen_type, s.status, s.collected_at, s.received_at,
                   o.order_number
            FROM samples s
            JOIN test_orders o ON o.id = s.order_id
            WHERE s.tenant_id = ?
            ORDER BY s.created_at DESC
            LIMIT 100
            """,
            principal.tenantId()
        );
    }

    @PostMapping("/orders/{orderId}/report/authorize")
    @Transactional
    public Map<String, Object> authorizeReport(
        @AuthenticationPrincipal LabCarePrincipal principal,
        @PathVariable UUID orderId
    ) {
        if (!List.of("Laboratory Owner", "Laboratory Administrator", "Pathologist", "Report Approver")
            .contains(principal.role())) {
            throw new org.springframework.security.access.AccessDeniedException("Only an authorized reviewer can release reports");
        }
        Integer itemCount = jdbc.queryForObject(
            "SELECT COUNT(*) FROM order_items oi JOIN test_orders o ON o.id = oi.order_id WHERE o.id = ? AND o.tenant_id = ?",
            Integer.class, orderId, principal.tenantId()
        );
        Integer authorizedCount = jdbc.queryForObject(
            """
            SELECT COUNT(*) FROM order_items oi
            JOIN test_orders o ON o.id = oi.order_id
            JOIN test_results tr ON tr.order_item_id = oi.id AND tr.tenant_id = o.tenant_id
            WHERE o.id = ? AND o.tenant_id = ? AND tr.status = 'AUTHORIZED'
            """,
            Integer.class, orderId, principal.tenantId()
        );
        if (itemCount == null || itemCount == 0 || !itemCount.equals(authorizedCount)) {
            throw new IllegalArgumentException("Authorize every test result before releasing the report");
        }
        UUID reportId = jdbc.query(
            "SELECT id FROM medical_reports WHERE tenant_id = ? AND order_id = ?",
            rs -> rs.next() ? rs.getObject("id", UUID.class) : null,
            principal.tenantId(), orderId
        );
        if (reportId == null) {
            reportId = jdbc.queryForObject(
                """
                INSERT INTO medical_reports(tenant_id, order_id, status, authorized_at, authorized_by)
                VALUES (?, ?, 'AUTHORIZED', CURRENT_TIMESTAMP, ?)
                RETURNING id
                """,
                UUID.class,
                principal.tenantId(), orderId, principal.userId()
            );
        } else {
            Integer hasFinalPdf = jdbc.queryForObject(
                "SELECT CASE WHEN pdf_data IS NULL THEN 0 ELSE 1 END FROM medical_reports WHERE id = ? AND tenant_id = ?",
                Integer.class, reportId, principal.tenantId()
            );
            if (Integer.valueOf(1).equals(hasFinalPdf)) {
                throw new IllegalStateException("A finalized report cannot be silently re-authorized or overwritten");
            }
            jdbc.update(
                "UPDATE medical_reports SET status = 'AUTHORIZED', authorized_at = CURRENT_TIMESTAMP, authorized_by = ?, updated_at = CURRENT_TIMESTAMP WHERE id = ?",
                principal.userId(), reportId
            );
        }
        jdbc.update(
            "UPDATE test_orders SET status = 'REPORTED', updated_at = CURRENT_TIMESTAMP WHERE id = ? AND tenant_id = ?",
            orderId, principal.tenantId()
        );
        return Map.of("reportId", reportId.toString(), "status", "AUTHORIZED");
    }
}
