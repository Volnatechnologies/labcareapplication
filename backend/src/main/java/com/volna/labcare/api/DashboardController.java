package com.volna.labcare.api;

import com.volna.labcare.security.LabCarePrincipal;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.List;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/dashboard")
public class DashboardController {

    private final JdbcTemplate jdbc;

    public DashboardController(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @GetMapping
    public Map<String, Object> dashboard(@AuthenticationPrincipal LabCarePrincipal principal) {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("todayOrders", jdbc.queryForObject(
            "SELECT COUNT(*) FROM test_orders WHERE tenant_id = ? AND created_at >= CURRENT_DATE",
            Integer.class, principal.tenantId()));
        result.put("samplesCollected", jdbc.queryForObject(
            "SELECT COUNT(*) FROM samples WHERE tenant_id = ? AND status = 'COLLECTED'",
            Integer.class, principal.tenantId()));
        result.put("pendingReports", jdbc.queryForObject(
            "SELECT COUNT(*) FROM test_orders WHERE tenant_id = ? AND status != 'REPORTED'",
            Integer.class, principal.tenantId()));
        result.put("todayRevenue", jdbc.queryForObject(
            "SELECT COALESCE(SUM(amount), 0) FROM payments WHERE tenant_id = ? AND received_at >= CURRENT_DATE",
            java.math.BigDecimal.class, principal.tenantId()));
        result.put("todayRegistrations", jdbc.queryForObject(
            "SELECT COUNT(*) FROM patients WHERE tenant_id = ? AND created_at >= CURRENT_DATE AND deleted_at IS NULL",
            Integer.class, principal.tenantId()));
        result.put("samplesAwaiting", jdbc.queryForObject(
            "SELECT COUNT(*) FROM samples WHERE tenant_id = ? AND status IN ('AWAITING_COLLECTION','PENDING')",
            Integer.class, principal.tenantId()));
        result.put("pendingResults", jdbc.queryForObject(
            "SELECT COUNT(*) FROM test_results WHERE tenant_id = ? AND status IN ('DRAFT','SUBMITTED')",
            Integer.class, principal.tenantId()));
        result.put("reportsAwaiting", jdbc.queryForObject(
            "SELECT COUNT(*) FROM medical_reports WHERE tenant_id = ? AND status IN ('PENDING','DRAFT','APPROVED')",
            Integer.class, principal.tenantId()));
        result.put("completedReports", jdbc.queryForObject(
            "SELECT COUNT(*) FROM medical_reports WHERE tenant_id = ? AND status = 'AUTHORIZED'",
            Integer.class, principal.tenantId()));
        result.put("outstanding", jdbc.queryForObject(
            "SELECT COALESCE(SUM(total-paid_amount),0) FROM invoices WHERE tenant_id=? AND status<> 'CANCELLED'",
            java.math.BigDecimal.class, principal.tenantId()));
        result.put("lowStock", jdbc.queryForList(
            """
            SELECT i.id,i.sku,i.name,i.reorder_level,
                   COALESCE(SUM(sb.quantity),0) AS stock_quantity
            FROM inventory_items i
            LEFT JOIN stock_batches sb ON sb.item_id=i.id AND sb.tenant_id=i.tenant_id
            WHERE i.tenant_id=? AND i.deleted_at IS NULL
            GROUP BY i.id,i.sku,i.name,i.reorder_level
            HAVING COALESCE(SUM(sb.quantity),0)<=i.reorder_level
            ORDER BY i.name LIMIT 10
            """, principal.tenantId()));
        result.put("recentOrders", jdbc.queryForList(
            "SELECT o.id,o.order_number,o.status,o.created_at,p.full_name AS patient_name FROM test_orders o JOIN patients p ON p.id=o.patient_id WHERE o.tenant_id=? ORDER BY o.created_at DESC LIMIT 8",
            principal.tenantId()));
        result.put("recentPayments", jdbc.queryForList(
            "SELECT p.id,p.amount,p.method,p.reference,p.received_at,i.invoice_number FROM payments p JOIN invoices i ON i.id=p.invoice_id WHERE p.tenant_id=? ORDER BY p.received_at DESC LIMIT 8",
            principal.tenantId()));
        result.put("upcomingAppointments", jdbc.queryForList(
            "SELECT a.id,a.appointment_at,a.type,a.status,p.full_name AS patient_name FROM appointments a JOIN patients p ON p.id=a.patient_id WHERE a.tenant_id=? AND a.appointment_at>=CURRENT_TIMESTAMP AND a.status='SCHEDULED' ORDER BY a.appointment_at LIMIT 8",
            principal.tenantId()));
        result.put("revenueTrend", jdbc.queryForList(
            "SELECT to_char(received_at,'YYYY-MM-DD') AS date, COALESCE(SUM(amount),0) AS value FROM payments WHERE tenant_id=? AND received_at>=CURRENT_TIMESTAMP-INTERVAL '30 days' GROUP BY to_char(received_at,'YYYY-MM-DD') ORDER BY date",
            principal.tenantId()));
        result.put("patientTrend", jdbc.queryForList(
            "SELECT to_char(created_at,'YYYY-MM-DD') AS date, COUNT(*) AS value FROM patients WHERE tenant_id=? AND created_at>=CURRENT_TIMESTAMP-INTERVAL '30 days' GROUP BY to_char(created_at,'YYYY-MM-DD') ORDER BY date",
            principal.tenantId()));
        result.put("sampleStatus", jdbc.queryForList(
            "SELECT status,COUNT(*) AS value FROM samples WHERE tenant_id=? GROUP BY status",
            principal.tenantId()));
        return result;
    }
}
