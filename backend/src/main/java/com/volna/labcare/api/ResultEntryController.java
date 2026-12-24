package com.volna.labcare.api;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.volna.labcare.config.ConflictException;
import com.volna.labcare.config.FieldValidationException;
import com.volna.labcare.security.LabCarePrincipal;
import jakarta.persistence.EntityNotFoundException;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/reports")
public class ResultEntryController {

    private static final List<String> REVIEWER_ROLES = List.of(
        "Laboratory Owner", "Laboratory Administrator", "Pathologist", "Report Approver"
    );

    private final JdbcTemplate jdbc;
    private final ObjectMapper objectMapper = new ObjectMapper();

    public ResultEntryController(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public record ParameterEntryInput(
        UUID parameterId,
        String value,
        BigDecimal numericValue,
        String textualValue,
        String flag,
        String remark
    ) {}

    public record PanelEntryInput(
        UUID orderItemId,
        String comment,
        List<ParameterEntryInput> parameters
    ) {}

    public record BulkSaveRequest(
        Integer expectedRevision,
        UUID sampleId,
        List<PanelEntryInput> panels
    ) {}

    public record RevisionRequest(Integer expectedRevision, String comment) {}

    public record AmendRequest(
        Integer expectedRevision,
        @NotBlank String reason,
        List<PanelEntryInput> panels
    ) {}

    @GetMapping("/pending")
    public List<Map<String, Object>> pendingOrders(
        @AuthenticationPrincipal LabCarePrincipal principal,
        @RequestParam(required = false, defaultValue = "") String query,
        @RequestParam(required = false, defaultValue = "ALL") String status
    ) {
        String normalized = query.trim().toLowerCase();
        String pattern = "%" + normalized + "%";
        String filterStatus = status.trim().toUpperCase();
        return jdbc.queryForList(
            """
            SELECT o.id AS order_id, o.order_number, o.status AS order_status,
                   o.result_revision, o.created_at,
                   p.id AS patient_id, p.full_name AS patient_name, p.patient_number,
                   p.sex, p.date_of_birth,
                   s.id AS sample_id, s.barcode AS accession_number,
                   s.specimen_type, COALESCE(s.status, 'NOT_CREATED') AS sample_status,
                   mr.id AS report_id, COALESCE(mr.status, 'PENDING') AS report_status,
                   mr.authorized_at,
                   (SELECT COUNT(*) FROM order_items oi WHERE oi.order_id = o.id) AS total_panels,
                   (SELECT COUNT(*) FROM order_items oi
                    JOIN test_results tr ON tr.order_item_id = oi.id AND tr.tenant_id = o.tenant_id
                    WHERE oi.order_id = o.id AND tr.status = 'AUTHORIZED') AS authorized_panels,
                   (SELECT COUNT(*) FROM order_items oi
                    JOIN test_results tr ON tr.order_item_id = oi.id AND tr.tenant_id = o.tenant_id
                    WHERE oi.order_id = o.id AND tr.status IN ('SUBMITTED', 'APPROVED')) AS submitted_panels,
                   (SELECT STRING_AGG(t.name, ', ' ORDER BY t.name)
                    FROM order_items oi JOIN tests t ON t.id = oi.test_id
                    WHERE oi.order_id = o.id) AS investigation_names
            FROM test_orders o
            JOIN patients p ON p.id = o.patient_id
            LEFT JOIN medical_reports mr ON mr.order_id = o.id AND mr.tenant_id = o.tenant_id
            LEFT JOIN LATERAL (
                SELECT sm.id, sm.barcode, sm.specimen_type, sm.status
                FROM samples sm
                WHERE sm.order_id = o.id AND sm.tenant_id = o.tenant_id
                ORDER BY sm.created_at DESC
                LIMIT 1
            ) s ON true
            WHERE o.tenant_id = ?
              AND (? = '' OR lower(o.order_number) LIKE ? OR lower(p.full_name) LIKE ?
                   OR lower(p.patient_number) LIKE ? OR lower(COALESCE(s.barcode, '')) LIKE ?)
              AND (? = 'ALL'
                   OR (? = 'PENDING' AND COALESCE(mr.status, 'PENDING') <> 'AUTHORIZED')
                   OR (? = 'AUTHORIZED' AND COALESCE(mr.status, 'PENDING') = 'AUTHORIZED'))
            ORDER BY o.created_at DESC
            LIMIT 200
            """,
            principal.tenantId(),
            normalized, pattern, pattern, pattern, pattern,
            filterStatus, filterStatus, filterStatus
        );
    }

    @GetMapping("/{orderId}/entry")
    public Map<String, Object> getEntry(
        @AuthenticationPrincipal LabCarePrincipal principal,
        @PathVariable UUID orderId
    ) {
        List<Map<String, Object>> orders = jdbc.queryForList(
            """
            SELECT o.id AS order_id, o.order_number, o.status AS order_status,
                   o.result_revision, o.clinical_notes, o.created_at,
                   p.id AS patient_id, p.full_name AS patient_name, p.patient_number,
                   p.sex, p.date_of_birth, p.phone AS patient_phone,
                   d.name AS doctor_name,
                   s.id AS sample_id, s.barcode AS accession_number,
                   s.specimen_type, COALESCE(s.status, 'NOT_CREATED') AS sample_status,
                   s.collected_at, s.received_at,
                   mr.id AS report_id, COALESCE(mr.status, 'PENDING') AS report_status,
                   mr.authorized_at, mr.amended_at, mr.amendment_reason,
                   (mr.pdf_data IS NOT NULL) AS pdf_generated
            FROM test_orders o
            JOIN patients p ON p.id = o.patient_id
            LEFT JOIN doctors d ON d.id = o.doctor_id
            LEFT JOIN medical_reports mr ON mr.order_id = o.id AND mr.tenant_id = o.tenant_id
            LEFT JOIN LATERAL (
                SELECT sm.id, sm.barcode, sm.specimen_type, sm.status, sm.collected_at, sm.received_at
                FROM samples sm
                WHERE sm.order_id = o.id AND sm.tenant_id = o.tenant_id
                ORDER BY sm.created_at DESC
                LIMIT 1
            ) s ON true
            WHERE o.id = ? AND o.tenant_id = ?
            """,
            orderId, principal.tenantId()
        );
        if (orders.isEmpty()) {
            throw new EntityNotFoundException("Order not found");
        }
        Map<String, Object> order = orders.get(0);

        List<Map<String, Object>> panelRows = jdbc.queryForList(
            """
            SELECT oi.id AS order_item_id, t.id AS test_id, t.code AS test_code,
                   t.name AS test_name, t.specimen_type,
                   tr.id AS result_id, COALESCE(tr.status, 'NOT_STARTED') AS result_status,
                   COALESCE(tr.version, 0) AS version,
                   tr.professional_comment, tr.amended_at, tr.amendment_reason
            FROM order_items oi
            JOIN tests t ON t.id = oi.test_id
            JOIN test_orders o ON o.id = oi.order_id
            LEFT JOIN test_results tr ON tr.order_item_id = oi.id AND tr.tenant_id = o.tenant_id
            WHERE o.id = ? AND o.tenant_id = ?
            ORDER BY t.name
            """,
            orderId, principal.tenantId()
        );

        List<Map<String, Object>> paramRows = loadOrderParametersWithRanges(principal.tenantId(), orderId);
        Map<UUID, List<Map<String, Object>>> paramsByOrderItem = new LinkedHashMap<>();
        for (Map<String, Object> row : paramRows) {
            UUID oiId = (UUID) row.get("order_item_id");
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("parameterId", row.get("parameter_id"));
            item.put("code", row.get("code"));
            item.put("name", row.get("name"));
            item.put("parameterType", row.get("parameter_type"));
            item.put("unit", row.get("unit"));
            item.put("decimalPlaces", row.get("decimal_places"));
            item.put("sortOrder", row.get("sort_order"));
            item.put("required", row.get("required"));
            item.put("formula", row.get("formula"));
            item.put("allowedOptions", parseAllowedOptions(row.get("allowed_options")));
            item.put("lowValue", row.get("low_value"));
            item.put("highValue", row.get("high_value"));
            item.put("textualRange", row.get("textual_range"));
            item.put("referenceDisplay", formatReferenceRange(row));
            item.put("numericValue", row.get("numeric_value"));
            item.put("textualValue", row.get("textual_value"));
            item.put("value", row.get("numeric_value") != null
                ? stripTrailingForDisplay(row.get("numeric_value"))
                : (row.get("textual_value") != null ? String.valueOf(row.get("textual_value")) : ""));
            item.put("flag", row.get("flag") != null ? row.get("flag") : "PENDING");
            item.put("remark", row.get("remark") != null ? row.get("remark") : "");
            item.put("unitSnapshot", row.get("unit_snapshot"));
            item.put("rangeSnapshot", row.get("range_snapshot"));
            paramsByOrderItem.computeIfAbsent(oiId, key -> new ArrayList<>()).add(item);
        }

        List<Map<String, Object>> panels = new ArrayList<>();
        for (Map<String, Object> pRow : panelRows) {
            UUID oiId = (UUID) pRow.get("order_item_id");
            Map<String, Object> panel = new LinkedHashMap<>();
            panel.put("orderItemId", oiId);
            panel.put("testId", pRow.get("test_id"));
            panel.put("testCode", pRow.get("test_code"));
            panel.put("testName", pRow.get("test_name"));
            panel.put("specimenType", pRow.get("specimen_type"));
            panel.put("resultId", pRow.get("result_id"));
            panel.put("resultStatus", pRow.get("result_status"));
            panel.put("version", pRow.get("version"));
            panel.put("comment", pRow.get("professional_comment") == null ? "" : pRow.get("professional_comment"));
            panel.put("amendedAt", pRow.get("amended_at"));
            panel.put("amendmentReason", pRow.get("amendment_reason"));
            panel.put("parameters", paramsByOrderItem.getOrDefault(oiId, List.of()));
            panels.add(panel);
        }

        List<Map<String, Object>> revisions = jdbc.queryForList(
            """
            SELECT rr.id, rr.revision_number, rr.action, rr.reason, rr.created_at,
                   u.full_name AS actor_name
            FROM result_revisions rr
            LEFT JOIN users u ON u.id = rr.actor_id
            WHERE rr.tenant_id = ? AND rr.order_id = ?
            ORDER BY rr.created_at DESC
            LIMIT 20
            """,
            principal.tenantId(), orderId
        );

        Map<String, Object> response = new LinkedHashMap<>();
        response.put("order", order);
        response.put("revision", order.get("result_revision"));
        response.put("panels", panels);
        response.put("revisions", revisions);
        return response;
    }

    @PutMapping("/{orderId}/results")
    @Transactional
    public Map<String, Object> bulkSave(
        @AuthenticationPrincipal LabCarePrincipal principal,
        @PathVariable UUID orderId,
        @Valid @RequestBody BulkSaveRequest request
    ) throws Exception {
        int newRevision = bumpOrderRevision(principal.tenantId(), orderId, request.expectedRevision());
        UUID sampleId = resolveSampleId(principal.tenantId(), orderId, request.sampleId());
        Map<String, Object> summary = persistPanels(
            principal, orderId, sampleId, request.panels(), false, null
        );
        recordRevisionAndAudit(
            principal, orderId, null, newRevision, "DRAFT_SAVED", null,
            Map.of("savedPanels", summary.get("savedPanels"), "savedParameters", summary.get("savedParameters"))
        );
        Map<String, Object> response = new LinkedHashMap<>();
        response.put("orderId", orderId.toString());
        response.put("revision", newRevision);
        response.put("savedPanels", summary.get("savedPanels"));
        response.put("savedParameters", summary.get("savedParameters"));
        response.put("status", "DRAFT");
        return response;
    }

    @PostMapping("/{orderId}/submit")
    @Transactional
    public Map<String, Object> submitOrder(
        @AuthenticationPrincipal LabCarePrincipal principal,
        @PathVariable UUID orderId,
        @RequestBody(required = false) RevisionRequest request
    ) throws Exception {
        Integer expectedRevision = request == null ? null : request.expectedRevision();
        int newRevision = bumpOrderRevision(principal.tenantId(), orderId, expectedRevision);

        List<Map<String, Object>> samples = jdbc.queryForList(
            "SELECT id, status FROM samples WHERE order_id = ? AND tenant_id = ? ORDER BY created_at DESC LIMIT 1",
            orderId, principal.tenantId()
        );
        if (samples.isEmpty() || !"RECEIVED".equals(samples.get(0).get("status"))) {
            throw new IllegalArgumentException("Only orders with a sample received by the laboratory can be submitted for review");
        }
        UUID sampleId = (UUID) samples.get(0).get("id");

        List<Map<String, Object>> paramRows = loadOrderParametersWithRanges(principal.tenantId(), orderId);
        if (paramRows.isEmpty()) {
            throw new IllegalArgumentException("Configure at least one parameter before submitting results");
        }

        Map<String, String> missingErrors = new LinkedHashMap<>();
        Set<UUID> orderItemIds = new HashSet<>();
        for (Map<String, Object> row : paramRows) {
            orderItemIds.add((UUID) row.get("order_item_id"));
            String resultStatus = String.valueOf(row.get("result_status"));
            if ("AUTHORIZED".equals(resultStatus)) {
                continue;
            }
            boolean required = !Boolean.FALSE.equals(row.get("required"));
            boolean hasValue = row.get("numeric_value") != null || blankToNull(row.get("textual_value")) != null;
            if (required && !hasValue) {
                missingErrors.put(String.valueOf(row.get("parameter_id")), "Required parameter is missing a result");
            }
        }
        if (!missingErrors.isEmpty()) {
            throw new FieldValidationException("Enter all required parameter values before submitting for review", missingErrors);
        }

        int transitioned = 0;
        for (UUID orderItemId : orderItemIds) {
            List<Map<String, Object>> existing = jdbc.queryForList(
                "SELECT id, status FROM test_results WHERE tenant_id = ? AND order_item_id = ?",
                principal.tenantId(), orderItemId
            );
            if (existing.isEmpty()) {
                jdbc.update(
                    """
                    INSERT INTO test_results(tenant_id, order_item_id, sample_id, status, technician_id, version)
                    VALUES (?, ?, ?, 'SUBMITTED', ?, 1)
                    """,
                    principal.tenantId(), orderItemId, sampleId, principal.userId()
                );
                transitioned++;
            } else if (!"AUTHORIZED".equals(existing.get(0).get("status"))) {
                jdbc.update(
                    """
                    UPDATE test_results
                    SET status = 'SUBMITTED', sample_id = COALESCE(sample_id, ?),
                        technician_id = ?, version = version + 1, updated_at = CURRENT_TIMESTAMP
                    WHERE id = ? AND tenant_id = ?
                    """,
                    sampleId, principal.userId(), existing.get(0).get("id"), principal.tenantId()
                );
                transitioned++;
            }
        }

        recordRevisionAndAudit(
            principal, orderId, null, newRevision, "SUBMITTED", null,
            Map.of("submittedPanels", transitioned)
        );
        return Map.of("orderId", orderId.toString(), "status", "SUBMITTED", "revision", newRevision);
    }

    @PostMapping("/{orderId}/authorize")
    @Transactional
    public Map<String, Object> authorizeOrder(
        @AuthenticationPrincipal LabCarePrincipal principal,
        @PathVariable UUID orderId,
        @RequestBody(required = false) RevisionRequest request
    ) throws Exception {
        if (!REVIEWER_ROLES.contains(principal.role())) {
            throw new AccessDeniedException("Only an authorized reviewer can authorize reports");
        }
        Integer expectedRevision = request == null ? null : request.expectedRevision();
        int newRevision = bumpOrderRevision(principal.tenantId(), orderId, expectedRevision);

        List<Map<String, Object>> panelRows = jdbc.queryForList(
            """
            SELECT oi.id AS order_item_id, tr.id AS result_id, COALESCE(tr.status, 'NOT_STARTED') AS result_status
            FROM order_items oi
            JOIN test_orders o ON o.id = oi.order_id
            LEFT JOIN test_results tr ON tr.order_item_id = oi.id AND tr.tenant_id = o.tenant_id
            WHERE o.id = ? AND o.tenant_id = ?
            """,
            orderId, principal.tenantId()
        );
        if (panelRows.isEmpty()) {
            throw new EntityNotFoundException("Order has no tests");
        }
        for (Map<String, Object> row : panelRows) {
            String status = String.valueOf(row.get("result_status"));
            if (!List.of("SUBMITTED", "APPROVED", "AUTHORIZED").contains(status)) {
                throw new IllegalArgumentException("All ordered panels must be submitted for review before authorization");
            }
        }

        List<Map<String, Object>> paramRows = loadOrderParametersWithRanges(principal.tenantId(), orderId);
        Map<String, String> missingErrors = new LinkedHashMap<>();
        for (Map<String, Object> row : paramRows) {
            boolean required = !Boolean.FALSE.equals(row.get("required"));
            boolean hasValue = row.get("numeric_value") != null || blankToNull(row.get("textual_value")) != null;
            if (required && !hasValue) {
                missingErrors.put(String.valueOf(row.get("parameter_id")), "Required parameter cannot be blank on authorization");
            }
        }
        if (!missingErrors.isEmpty()) {
            throw new FieldValidationException("All required parameter values must be entered before authorization", missingErrors);
        }

        String comment = request == null ? null : blankToNull(request.comment());
        for (Map<String, Object> row : panelRows) {
            UUID resultId = (UUID) row.get("result_id");
            if (resultId != null && !"AUTHORIZED".equals(row.get("result_status"))) {
                jdbc.update(
                    """
                    UPDATE test_results
                    SET status = 'AUTHORIZED',
                        reviewed_by = COALESCE(reviewed_by, ?),
                        authorized_by = ?,
                        professional_comment = COALESCE(?, professional_comment),
                        version = version + 1,
                        updated_at = CURRENT_TIMESTAMP
                    WHERE id = ? AND tenant_id = ?
                    """,
                    principal.userId(), principal.userId(), comment, resultId, principal.tenantId()
                );
            }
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
                UUID.class, principal.tenantId(), orderId, principal.userId()
            );
        } else {
            Integer hasFinalPdf = jdbc.queryForObject(
                "SELECT CASE WHEN pdf_data IS NULL THEN 0 ELSE 1 END FROM medical_reports WHERE id = ? AND tenant_id = ?",
                Integer.class, reportId, principal.tenantId()
            );
            if (Integer.valueOf(1).equals(hasFinalPdf)) {
                throw new ConflictException("This report is already finalized. Use the amendment workflow to update it.", newRevision);
            }
            jdbc.update(
                """
                UPDATE medical_reports
                SET status = 'AUTHORIZED', authorized_at = CURRENT_TIMESTAMP,
                    authorized_by = ?, updated_at = CURRENT_TIMESTAMP
                WHERE id = ? AND tenant_id = ?
                """,
                principal.userId(), reportId, principal.tenantId()
            );
        }

        jdbc.update(
            "UPDATE test_orders SET status = 'REPORTED', updated_at = CURRENT_TIMESTAMP WHERE id = ? AND tenant_id = ?",
            orderId, principal.tenantId()
        );
        recordRevisionAndAudit(
            principal, orderId, null, newRevision, "AUTHORIZED", comment,
            Map.of("reportId", reportId.toString(), "panelsAuthorized", panelRows.size())
        );

        return Map.of(
            "orderId", orderId.toString(),
            "reportId", reportId.toString(),
            "status", "AUTHORIZED",
            "revision", newRevision
        );
    }

    @PostMapping("/{orderId}/amend")
    @Transactional
    public Map<String, Object> amendOrder(
        @AuthenticationPrincipal LabCarePrincipal principal,
        @PathVariable UUID orderId,
        @Valid @RequestBody AmendRequest request
    ) throws Exception {
        if (!REVIEWER_ROLES.contains(principal.role())) {
            throw new AccessDeniedException("Only an authorized reviewer can amend a finalized report");
        }
        int newRevision = bumpOrderRevision(principal.tenantId(), orderId, request.expectedRevision());
        UUID sampleId = resolveSampleId(principal.tenantId(), orderId, null);

        Map<String, Object> summary = persistPanels(
            principal, orderId, sampleId, request.panels(), true, request.reason().trim()
        );

        jdbc.update(
            """
            UPDATE medical_reports
            SET amended_at = CURRENT_TIMESTAMP,
                amendment_reason = ?,
                pdf_data = NULL,
                updated_at = CURRENT_TIMESTAMP
            WHERE tenant_id = ? AND order_id = ?
            """,
            request.reason().trim(), principal.tenantId(), orderId
        );

        recordRevisionAndAudit(
            principal, orderId, null, newRevision, "AMENDED", request.reason().trim(),
            Map.of("amendedPanels", summary.get("savedPanels"), "amendedParameters", summary.get("savedParameters"))
        );

        return Map.of(
            "orderId", orderId.toString(),
            "status", "AMENDED",
            "revision", newRevision,
            "reason", request.reason().trim()
        );
    }

    private Map<String, Object> persistPanels(
        LabCarePrincipal principal,
        UUID orderId,
        UUID sampleId,
        List<PanelEntryInput> panels,
        boolean amendmentMode,
        String amendmentReason
    ) {
        if (panels == null || panels.isEmpty()) {
            throw new IllegalArgumentException("At least one panel is required");
        }

        List<Map<String, Object>> paramRows = loadOrderParametersWithRanges(principal.tenantId(), orderId);
        Map<UUID, Map<UUID, Map<String, Object>>> metaByOrderItem = new HashMap<>();
        Set<UUID> validOrderItems = new HashSet<>();
        for (Map<String, Object> row : paramRows) {
            UUID oiId = (UUID) row.get("order_item_id");
            UUID pId = (UUID) row.get("parameter_id");
            validOrderItems.add(oiId);
            metaByOrderItem.computeIfAbsent(oiId, k -> new HashMap<>()).put(pId, row);
        }
        for (UUID oiId : jdbc.queryForList(
            "SELECT oi.id FROM order_items oi JOIN test_orders o ON o.id = oi.order_id WHERE o.id = ? AND o.tenant_id = ?",
            UUID.class, orderId, principal.tenantId()
        )) {
            validOrderItems.add(oiId);
        }

        Map<String, String> fieldErrors = new LinkedHashMap<>();
        record ValidatedParam(UUID parameterId, BigDecimal numericValue, String textualValue, String flag, String remark,
                              String unitSnapshot, String rangeSnapshot) {}
        Map<UUID, List<ValidatedParam>> validatedByPanel = new LinkedHashMap<>();

        for (PanelEntryInput panel : panels) {
            if (panel.orderItemId() == null || !validOrderItems.contains(panel.orderItemId())) {
                throw new IllegalArgumentException("One of the submitted panels does not belong to this order");
            }
            Map<UUID, Map<String, Object>> allowedParams = metaByOrderItem.getOrDefault(panel.orderItemId(), Map.of());
            Set<UUID> seenParams = new HashSet<>();
            List<ValidatedParam> validatedList = new ArrayList<>();

            if (panel.parameters() != null) for (ParameterEntryInput input : panel.parameters()) {
                if (input.parameterId() == null || !allowedParams.containsKey(input.parameterId())) {
                    throw new IllegalArgumentException("A parameter does not belong to the selected test panel");
                }
                if (!seenParams.add(input.parameterId())) {
                    fieldErrors.put(input.parameterId().toString(), "Duplicate parameter entry");
                    continue;
                }

                Map<String, Object> meta = allowedParams.get(input.parameterId());
                String paramType = meta.get("parameter_type") == null
                    ? "NUMERIC"
                    : String.valueOf(meta.get("parameter_type")).toUpperCase();
                Integer decimalPlaces = meta.get("decimal_places") instanceof Number n ? n.intValue() : null;
                List<String> allowedOptions = parseAllowedOptions(meta.get("allowed_options"));

                String rawValue = input.value() != null ? input.value().trim() : null;
                BigDecimal resolvedNumeric = input.numericValue();
                String resolvedText = blankToNull(input.textualValue());

                if (rawValue != null) {
                    if (rawValue.isEmpty()) {
                        resolvedNumeric = null;
                        resolvedText = null;
                    } else if ("NUMERIC".equals(paramType) || "CALCULATED".equals(paramType)) {
                        try {
                            resolvedNumeric = new BigDecimal(rawValue);
                            resolvedText = null;
                        } catch (NumberFormatException ex) {
                            fieldErrors.put(input.parameterId().toString(), "Enter a valid numeric value");
                            continue;
                        }
                    } else {
                        resolvedNumeric = null;
                        resolvedText = rawValue;
                    }
                }

                if (("NUMERIC".equals(paramType) || "CALCULATED".equals(paramType)) && resolvedNumeric != null) {
                    if (decimalPlaces != null && resolvedNumeric.stripTrailingZeros().scale() > decimalPlaces) {
                        fieldErrors.put(
                            input.parameterId().toString(),
                            "Maximum " + decimalPlaces + " decimal place(s) allowed (values are not rounded automatically)"
                        );
                        continue;
                    }
                }

                if ("QUALITATIVE".equals(paramType) && resolvedText != null && !allowedOptions.isEmpty()) {
                    String candidateText = resolvedText; String match = allowedOptions.stream()
                        .filter(opt -> opt.equalsIgnoreCase(candidateText))
                        .findFirst()
                        .orElse(null);
                    if (match == null) {
                        fieldErrors.put(
                            input.parameterId().toString(),
                            "Allowed values: " + String.join(", ", allowedOptions)
                        );
                        continue;
                    }
                    resolvedText = match;
                }

                String resolvedFlag = computeFlag(resolvedNumeric, resolvedText, blankToNull(input.flag()), meta);
                String unitSnapshot = meta.get("unit") == null ? null : String.valueOf(meta.get("unit"));
                String rangeSnapshot = formatReferenceRange(meta);

                validatedList.add(new ValidatedParam(
                    input.parameterId(), resolvedNumeric, resolvedText, resolvedFlag,
                    blankToNull(input.remark()), unitSnapshot, rangeSnapshot
                ));
            }
            validatedByPanel.put(panel.orderItemId(), validatedList);
        }

        if (!fieldErrors.isEmpty()) {
            throw new FieldValidationException("Please correct the highlighted parameter errors", fieldErrors);
        }

        int savedParameters = 0;
        for (PanelEntryInput panel : panels) {
            List<Map<String, Object>> existing = jdbc.queryForList(
                "SELECT id, status FROM test_results WHERE tenant_id = ? AND order_item_id = ?",
                principal.tenantId(), panel.orderItemId()
            );

            UUID resultId;
            if (existing.isEmpty()) {
                if (amendmentMode) {
                    throw new IllegalArgumentException("Cannot amend a panel that has not been authorized");
                }
                resultId = jdbc.queryForObject(
                    """
                    INSERT INTO test_results(tenant_id, order_item_id, sample_id, status, technician_id, professional_comment, version)
                    VALUES (?, ?, ?, 'DRAFT', ?, ?, 1)
                    RETURNING id
                    """,
                    UUID.class,
                    principal.tenantId(), panel.orderItemId(), sampleId, principal.userId(), blankToNull(panel.comment())
                );
            } else {
                resultId = (UUID) existing.get(0).get("id");
                String currentStatus = String.valueOf(existing.get(0).get("status"));
                if ("AUTHORIZED".equals(currentStatus) && !amendmentMode) {
                    throw new ConflictException("Authorized results cannot be overwritten directly. Use the amendment workflow.");
                }
                if (amendmentMode) {
                    jdbc.update(
                        """
                        UPDATE test_results
                        SET professional_comment = ?,
                            amended_at = CURRENT_TIMESTAMP,
                            amended_by = ?,
                            amendment_reason = ?,
                            version = version + 1,
                            updated_at = CURRENT_TIMESTAMP
                        WHERE id = ? AND tenant_id = ?
                        """,
                        blankToNull(panel.comment()), principal.userId(), amendmentReason,
                        resultId, principal.tenantId()
                    );
                } else {
                    jdbc.update(
                        """
                        UPDATE test_results
                        SET sample_id = COALESCE(?, sample_id),
                            status = 'DRAFT',
                            technician_id = ?,
                            professional_comment = ?,
                            version = version + 1,
                            updated_at = CURRENT_TIMESTAMP
                        WHERE id = ? AND tenant_id = ?
                        """,
                        sampleId, principal.userId(), blankToNull(panel.comment()),
                        resultId, principal.tenantId()
                    );
                }
            }

            for (ValidatedParam param : validatedByPanel.getOrDefault(panel.orderItemId(), List.of())) {
                jdbc.update(
                    """
                    INSERT INTO result_parameters(
                        result_id, parameter_id, numeric_value, textual_value,
                        flag, remark, unit_snapshot, range_snapshot, updated_at
                    ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, CURRENT_TIMESTAMP)
                    ON CONFLICT (result_id, parameter_id) DO UPDATE SET
                        numeric_value = EXCLUDED.numeric_value,
                        textual_value = EXCLUDED.textual_value,
                        flag = EXCLUDED.flag,
                        remark = EXCLUDED.remark,
                        unit_snapshot = EXCLUDED.unit_snapshot,
                        range_snapshot = EXCLUDED.range_snapshot,
                        updated_at = CURRENT_TIMESTAMP
                    """,
                    resultId, param.parameterId(), param.numericValue(), param.textualValue(),
                    param.flag(), param.remark(), param.unitSnapshot(), param.rangeSnapshot()
                );
                savedParameters++;
            }
        }

        return Map.of("savedPanels", panels.size(), "savedParameters", savedParameters);
    }

    private int bumpOrderRevision(UUID tenantId, UUID orderId, Integer expectedRevision) {
        List<Integer> currentRows = jdbc.queryForList(
            "SELECT result_revision FROM test_orders WHERE id = ? AND tenant_id = ?",
            Integer.class, orderId, tenantId
        );
        if (currentRows.isEmpty()) {
            throw new EntityNotFoundException("Order not found");
        }
        int currentRevision = currentRows.get(0);
        if (expectedRevision != null) {
            int updated = jdbc.update(
                """
                UPDATE test_orders
                SET result_revision = result_revision + 1, updated_at = CURRENT_TIMESTAMP
                WHERE id = ? AND tenant_id = ? AND result_revision = ?
                """,
                orderId, tenantId, expectedRevision
            );
            if (updated == 0) {
                throw new ConflictException(
                    "Results were updated in another session (expected revision " + expectedRevision
                        + ", current revision " + currentRevision + "). Reload to avoid overwriting changes.",
                    currentRevision
                );
            }
            return expectedRevision + 1;
        }
        jdbc.update(
            "UPDATE test_orders SET result_revision = result_revision + 1, updated_at = CURRENT_TIMESTAMP WHERE id = ? AND tenant_id = ?",
            orderId, tenantId
        );
        return currentRevision + 1;
    }

    private UUID resolveSampleId(UUID tenantId, UUID orderId, UUID requestedSampleId) {
        if (requestedSampleId != null) {
            Integer count = jdbc.queryForObject(
                "SELECT COUNT(*) FROM samples WHERE id = ? AND order_id = ? AND tenant_id = ?",
                Integer.class, requestedSampleId, orderId, tenantId
            );
            if (count == null || count == 0) {
                throw new IllegalArgumentException("Selected sample does not belong to this order");
            }
            return requestedSampleId;
        }
        List<UUID> latest = jdbc.queryForList(
            "SELECT id FROM samples WHERE order_id = ? AND tenant_id = ? ORDER BY created_at DESC LIMIT 1",
            UUID.class, orderId, tenantId
        );
        return latest.isEmpty() ? null : latest.get(0);
    }

    private List<Map<String, Object>> loadOrderParametersWithRanges(UUID tenantId, UUID orderId) {
        return jdbc.queryForList(
            """
            SELECT oi.id AS order_item_id, t.id AS test_id, t.name AS test_name,
                   tp.id AS parameter_id, tp.code, tp.name, tp.unit, tp.decimal_places,
                   tp.sort_order, tp.parameter_type, tp.allowed_options::text AS allowed_options,
                   tp.required, tp.formula,
                   rr.low_value, rr.high_value, rr.textual_range,
                   rp.numeric_value, rp.textual_value, rp.flag, rp.remark,
                   rp.unit_snapshot, rp.range_snapshot,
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
                  AND (r.age_min_months IS NULL OR (p.date_of_birth IS NOT NULL AND r.age_min_months <=
                      (EXTRACT(YEAR FROM age(CURRENT_DATE, p.date_of_birth)) * 12
                       + EXTRACT(MONTH FROM age(CURRENT_DATE, p.date_of_birth)))))
                  AND (r.age_max_months IS NULL OR (p.date_of_birth IS NOT NULL AND r.age_max_months >=
                      (EXTRACT(YEAR FROM age(CURRENT_DATE, p.date_of_birth)) * 12
                       + EXTRACT(MONTH FROM age(CURRENT_DATE, p.date_of_birth)))))
                ORDER BY (r.sex IS NOT NULL) DESC, (r.age_min_months IS NOT NULL) DESC
                LIMIT 1
            ) rr ON true
            LEFT JOIN test_results tr ON tr.order_item_id = oi.id AND tr.tenant_id = o.tenant_id
            LEFT JOIN result_parameters rp ON rp.result_id = tr.id AND rp.parameter_id = tp.id
            WHERE o.id = ? AND o.tenant_id = ?
            ORDER BY t.name, tp.sort_order, tp.name
            """,
            orderId, tenantId
        );
    }

    private void recordRevisionAndAudit(
        LabCarePrincipal principal,
        UUID orderId,
        UUID resultId,
        int revisionNumber,
        String action,
        String reason,
        Map<String, Object> metadata
    ) throws Exception {
        String json = objectMapper.writeValueAsString(metadata);
        jdbc.update(
            """
            INSERT INTO result_revisions(tenant_id, order_id, result_id, revision_number, action, reason, snapshot, actor_id)
            VALUES (?, ?, ?, ?, ?, ?, CAST(? AS jsonb), ?)
            """,
            principal.tenantId(), orderId, resultId, revisionNumber, action, reason, json, principal.userId()
        );
        jdbc.update(
            """
            INSERT INTO audit_logs(tenant_id, user_id, action, entity_type, entity_id, details)
            VALUES (?, ?, ?, 'TEST_ORDER', ?, CAST(? AS jsonb))
            """,
            principal.tenantId(), principal.userId(), "RESULT_" + action, orderId, json
        );
    }

    private List<String> parseAllowedOptions(Object raw) {
        if (raw == null) return List.of();
        String text = String.valueOf(raw).trim();
        if (text.isEmpty() || "null".equalsIgnoreCase(text)) return List.of();
        try {
            return objectMapper.readValue(text, new TypeReference<List<String>>() {});
        } catch (Exception ex) {
            return List.of();
        }
    }

    private static String computeFlag(BigDecimal numericValue, String textualValue, String manualFlag, Map<String, Object> range) {
        if (numericValue == null && textualValue == null) return "PENDING";
        if (manualFlag != null && !manualFlag.equalsIgnoreCase("PENDING")) {
            return manualFlag.toUpperCase();
        }
        if (numericValue == null || range == null) return "NORMAL";
        BigDecimal low = toBigDecimal(range.get("low_value"));
        BigDecimal high = toBigDecimal(range.get("high_value"));
        if (low != null && numericValue.compareTo(low) < 0) return "LOW";
        if (high != null && numericValue.compareTo(high) > 0) return "HIGH";
        if (low != null || high != null) return "NORMAL";
        return "NORMAL";
    }

    private static String formatReferenceRange(Map<String, Object> row) {
        Object textual = row.get("textual_range");
        if (textual != null && !String.valueOf(textual).isBlank()) return String.valueOf(textual).trim();
        Object low = row.get("low_value");
        Object high = row.get("high_value");
        if (low != null && high != null) return stripTrailingForDisplay(low) + " - " + stripTrailingForDisplay(high);
        if (low != null) return ">= " + stripTrailingForDisplay(low);
        if (high != null) return "<= " + stripTrailingForDisplay(high);
        return "Lab configured";
    }

    private static String stripTrailingForDisplay(Object val) {
        if (val == null) return "";
        if (val instanceof BigDecimal bd) {
            return bd.stripTrailingZeros().toPlainString();
        }
        return String.valueOf(val);
    }

    private static String blankToNull(Object value) {
        if (value == null) return null;
        String text = String.valueOf(value).trim();
        return text.isEmpty() ? null : text;
    }

    private static BigDecimal toBigDecimal(Object value) {
        if (value == null) return null;
        if (value instanceof BigDecimal decimal) return decimal;
        if (value instanceof Number number) return BigDecimal.valueOf(number.doubleValue());
        try {
            return new BigDecimal(String.valueOf(value).trim());
        } catch (NumberFormatException ex) {
            return null;
        }
    }
}