package com.volna.labcare.api;

import com.volna.labcare.security.LabCarePrincipal;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Positive;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api")
public class BillingController {

    private final JdbcTemplate jdbc;

    public BillingController(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public record OrderRequest(
        UUID patientId,
        UUID doctorId,
        String clinicalNotes,
        @NotEmpty List<UUID> testIds
    ) {}

    public record PaymentRequest(
        @Positive BigDecimal amount,
        @NotBlank String method,
        String reference
    ) {}
    public record RefundRequest(@Positive BigDecimal amount, String reason) {}
    public record CreditNoteRequest(@Positive BigDecimal amount, String reason) {}

    @PostMapping("/orders")
    @Transactional
    public Map<String, Object> createOrder(
        @AuthenticationPrincipal LabCarePrincipal principal,
        @Valid @RequestBody OrderRequest request
    ) {
        if (request.testIds() == null || request.testIds().isEmpty()) {
            throw new IllegalArgumentException("Select at least one test");
        }
        if (request.testIds().stream().distinct().count() != request.testIds().size()) {
            throw new IllegalArgumentException("A test cannot be added to the order more than once");
        }
        Integer patientCount = jdbc.queryForObject(
            "SELECT COUNT(*) FROM patients WHERE id = ? AND tenant_id = ? AND deleted_at IS NULL",
            Integer.class, request.patientId(), principal.tenantId()
        );
        if (patientCount == null || patientCount == 0) {
            throw new jakarta.persistence.EntityNotFoundException("Patient not found");
        }
        long sequence = jdbc.queryForObject(
            "SELECT COUNT(*) FROM test_orders WHERE tenant_id = ?", Long.class, principal.tenantId()
        );
        String orderNumber = "ORD-" + String.format("%06d", sequence + 1);
        UUID orderId = jdbc.queryForObject(
            """
            INSERT INTO test_orders(tenant_id, branch_id, patient_id, doctor_id, order_number, clinical_notes, created_by)
            VALUES (?, ?, ?, ?, ?, ?, ?)
            RETURNING id
            """,
            UUID.class, principal.tenantId(), principal.branchId(), request.patientId(),
            request.doctorId(), orderNumber, request.clinicalNotes(), principal.userId()
        );

        BigDecimal subtotal = BigDecimal.ZERO;
        List<UUID> orderItemIds = new ArrayList<>();
        for (UUID testId : request.testIds()) {
            Map<String, Object> test = jdbc.queryForMap(
                "SELECT id, name, price FROM tests WHERE id = ? AND tenant_id = ? AND active = true",
                testId, principal.tenantId()
            );
            BigDecimal price = (BigDecimal) test.get("price");
            subtotal = subtotal.add(price);
            UUID orderItemId = jdbc.queryForObject(
                "INSERT INTO order_items(order_id, test_id, unit_price) VALUES (?, ?, ?) RETURNING id",
                UUID.class,
                orderId, testId, price
            );
            orderItemIds.add(orderItemId);
        }

        long invoiceSequence = jdbc.queryForObject(
            "SELECT COUNT(*) FROM invoices WHERE tenant_id = ?", Long.class, principal.tenantId()
        );
        String invoiceNumber = "INV-" + String.format("%06d", invoiceSequence + 1);
        UUID invoiceId = jdbc.queryForObject(
            """
            INSERT INTO invoices(tenant_id, branch_id, order_id, invoice_number, subtotal, total)
            VALUES (?, ?, ?, ?, ?, ?)
            RETURNING id
            """,
            UUID.class, principal.tenantId(), principal.branchId(), orderId, invoiceNumber, subtotal, subtotal
        );
        for (UUID orderItemId : orderItemIds) {
            Map<String, Object> item = jdbc.queryForMap(
                "SELECT oi.unit_price, t.name FROM order_items oi JOIN tests t ON t.id = oi.test_id WHERE oi.id = ?",
                orderItemId
            );
            BigDecimal linePrice = (BigDecimal) item.get("unit_price");
            jdbc.update(
                "INSERT INTO invoice_items(invoice_id, order_item_id, description, quantity, unit_price, line_total) VALUES (?, ?, ?, 1, ?, ?)",
                invoiceId, orderItemId, item.get("name"), linePrice, linePrice
            );
        }
        return Map.of("orderId", orderId.toString(), "orderNumber", orderNumber,
            "invoiceId", invoiceId.toString(), "invoiceNumber", invoiceNumber,
            "total", subtotal);
    }

    @GetMapping("/orders")
    public List<Map<String, Object>> orders(@AuthenticationPrincipal LabCarePrincipal principal) {
        return jdbc.queryForList(
            """
            SELECT o.id, o.order_number, o.status, o.created_at, p.full_name AS patient_name
            FROM test_orders o
            JOIN patients p ON p.id = o.patient_id
            WHERE o.tenant_id = ?
            ORDER BY o.created_at DESC
            LIMIT 100
            """,
            principal.tenantId()
        );
    }

    @PostMapping("/invoices/{invoiceId}/payments")
    @Transactional
    public Map<String, Object> receivePayment(
        @AuthenticationPrincipal LabCarePrincipal principal,
        @PathVariable UUID invoiceId,
        @Valid @RequestBody PaymentRequest request
    ) {
        Map<String, Object> invoice = jdbc.queryForMap(
            "SELECT id, total, paid_amount, status FROM invoices WHERE id = ? AND tenant_id = ?",
            invoiceId, principal.tenantId()
        );
        if ("CANCELLED".equals(invoice.get("status"))) {
            throw new IllegalArgumentException("Cannot receive payment for a cancelled invoice");
        }
        BigDecimal total = (BigDecimal) invoice.get("total");
        BigDecimal paid = (BigDecimal) invoice.get("paid_amount");
        BigDecimal remaining = total.subtract(paid);
        if (request.amount().compareTo(remaining) > 0) {
            throw new IllegalArgumentException("Payment exceeds outstanding balance");
        }
        jdbc.update(
            "INSERT INTO payments(tenant_id, invoice_id, amount, method, reference, received_by) VALUES (?, ?, ?, ?, ?, ?)",
            principal.tenantId(), invoiceId, request.amount(), request.method(), request.reference(), principal.userId()
        );
        BigDecimal newPaid = paid.add(request.amount());
        String status = newPaid.compareTo(total) >= 0 ? "PAID" : "PARTIAL";
        jdbc.update(
            "UPDATE invoices SET paid_amount = ?, status = ?, updated_at = CURRENT_TIMESTAMP WHERE id = ?",
            newPaid, status, invoiceId
        );
        return Map.of("paidAmount", newPaid, "outstanding", total.subtract(newPaid), "status", status);
    }

    @GetMapping("/financial-reports")
    public Map<String, Object> financialReports(
        @AuthenticationPrincipal LabCarePrincipal principal
    ) {
        java.math.BigDecimal totalBilled = jdbc.queryForObject(
            "SELECT COALESCE(SUM(total),0) FROM invoices WHERE tenant_id=?",
            java.math.BigDecimal.class, principal.tenantId()
        );
        java.math.BigDecimal collected = jdbc.queryForObject(
            "SELECT COALESCE(SUM(amount),0) FROM payments WHERE tenant_id=?",
            java.math.BigDecimal.class, principal.tenantId()
        );
        java.math.BigDecimal refunds = jdbc.queryForObject(
            "SELECT COALESCE(SUM(r.amount),0) FROM refunds r JOIN payments p ON p.id=r.payment_id WHERE r.tenant_id=?",
            java.math.BigDecimal.class, principal.tenantId()
        );
        java.util.List<Map<String, Object>> dailyCollections = jdbc.queryForList(
            """
            SELECT to_char(received_at,'YYYY-MM-DD') AS date, COALESCE(SUM(amount),0) AS amount
            FROM payments
            WHERE tenant_id=? AND received_at >= CURRENT_TIMESTAMP-INTERVAL '30 days'
            GROUP BY to_char(received_at,'YYYY-MM-DD')
            ORDER BY date
            """,
            principal.tenantId()
        );
        return Map.of(
            "totalBilled", totalBilled,
            "collected", collected,
            "refunds", refunds,
            "dailyCollections", dailyCollections
        );
    }

    @GetMapping("/invoices")
    public List<Map<String, Object>> invoices(@AuthenticationPrincipal LabCarePrincipal principal) {
        return jdbc.queryForList(
            """
            SELECT i.id, i.invoice_number, i.total, i.paid_amount, i.status, i.created_at,
                   o.order_number, p.full_name AS patient_name
            FROM invoices i
            JOIN test_orders o ON o.id = i.order_id
            JOIN patients p ON p.id = o.patient_id
            WHERE i.tenant_id = ?
            ORDER BY i.created_at DESC
            LIMIT 100
            """,
            principal.tenantId()
        );
    }

    @PostMapping("/invoices/{invoiceId}/cancel")
    @Transactional
    public Map<String, Object> cancelInvoice(
        @AuthenticationPrincipal LabCarePrincipal principal,
        @PathVariable UUID invoiceId
    ) {
        Map<String, Object> invoice = jdbc.queryForMap(
            "SELECT status, paid_amount FROM invoices WHERE id = ? AND tenant_id = ?",
            invoiceId, principal.tenantId()
        );
        if (!"UNPAID".equals(invoice.get("status"))) {
            throw new IllegalArgumentException("Only an unpaid invoice can be cancelled");
        }
        int updated = jdbc.update(
            "UPDATE invoices SET status = 'CANCELLED', cancelled_at = CURRENT_TIMESTAMP, updated_at = CURRENT_TIMESTAMP WHERE id = ? AND tenant_id = ?",
            invoiceId, principal.tenantId()
        );
        if (updated == 0) throw new jakarta.persistence.EntityNotFoundException("Invoice not found");
        return Map.of("status", "CANCELLED");
    }

    @PostMapping("/payments/{paymentId}/refund")
    @Transactional
    public Map<String, Object> refund(
        @AuthenticationPrincipal LabCarePrincipal principal,
        @PathVariable UUID paymentId,
        @Valid @RequestBody RefundRequest request
    ) {
        Map<String, Object> payment = jdbc.queryForMap(
            "SELECT amount FROM payments WHERE id = ? AND tenant_id = ?",
            paymentId, principal.tenantId()
        );
        BigDecimal paid = (BigDecimal) payment.get("amount");
        BigDecimal refunded = jdbc.queryForObject(
            "SELECT COALESCE(SUM(amount), 0) FROM refunds WHERE payment_id = ?",
            BigDecimal.class, paymentId
        );
        if (request.amount().compareTo(paid.subtract(refunded)) > 0) {
            throw new IllegalArgumentException("Refund exceeds available payment");
        }
        UUID refundId = jdbc.queryForObject(
            "INSERT INTO refunds(tenant_id, payment_id, amount, reason, refunded_by) VALUES (?, ?, ?, ?, ?) RETURNING id",
            UUID.class, principal.tenantId(), paymentId, request.amount(), request.reason(), principal.userId()
        );
        return Map.of("refundId", refundId.toString(), "amount", request.amount());
    }

    @PostMapping("/invoices/{invoiceId}/credit-notes")
    @Transactional
    public Map<String, Object> creditNote(
        @AuthenticationPrincipal LabCarePrincipal principal,
        @PathVariable UUID invoiceId,
        @Valid @RequestBody CreditNoteRequest request
    ) {
        Map<String, Object> invoice = jdbc.queryForMap(
            "SELECT total FROM invoices WHERE id = ? AND tenant_id = ?",
            invoiceId, principal.tenantId()
        );
        BigDecimal issued = jdbc.queryForObject(
            "SELECT COALESCE(SUM(amount), 0) FROM credit_notes WHERE invoice_id = ? AND tenant_id = ?",
            BigDecimal.class, invoiceId, principal.tenantId()
        );
        BigDecimal available = ((BigDecimal) invoice.get("total")).subtract(issued);
        if (request.amount().compareTo(available) > 0) {
            throw new IllegalArgumentException("Credit note exceeds the remaining invoice balance");
        }
        long sequence = jdbc.queryForObject(
            "SELECT COUNT(*) FROM credit_notes WHERE tenant_id = ?",
            Long.class, principal.tenantId()
        );
        UUID id = jdbc.queryForObject(
            "INSERT INTO credit_notes(tenant_id, invoice_id, credit_number, amount, reason, issued_by) VALUES (?, ?, ?, ?, ?, ?) RETURNING id",
            UUID.class, principal.tenantId(), invoiceId,
            "CN-" + String.format("%06d", sequence + 1),
            request.amount(), request.reason(), principal.userId()
        );
        return Map.of("id", id.toString());
    }
}
