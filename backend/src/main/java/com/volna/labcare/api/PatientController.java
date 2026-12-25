package com.volna.labcare.api;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.volna.labcare.config.ConflictException;
import com.volna.labcare.security.LabCarePrincipal;
import jakarta.persistence.EntityNotFoundException;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/patients")
public class PatientController {

    private final JdbcTemplate jdbc;
    private final AbhaAdapterService abhaAdapter;
    private final ObjectMapper objectMapper = new ObjectMapper();

    public PatientController(JdbcTemplate jdbc, AbhaAdapterService abhaAdapter) {
        this.jdbc = jdbc;
        this.abhaAdapter = abhaAdapter;
    }

    public record CreatePatientRequest(
        @NotBlank String fullName,
        LocalDate dateOfBirth,
        String sex,
        String phone,
        String email,
        String address,
        Boolean consentGiven
    ) {}

    public record AbhaInitiateRequest(
        @NotBlank String abhaIdentifier,
        String flowType,
        Boolean consentGiven
    ) {}

    public record AbhaVerifyRequest(
        @NotBlank String abhaIdentifier,
        @NotBlank String verificationCode,
        Boolean consentGiven,
        String correlationId
    ) {}

    public record AbhaDeclineRequest(String reason) {}

    @GetMapping
    public List<?> search(
        @AuthenticationPrincipal LabCarePrincipal principal,
        @RequestParam(required = false, defaultValue = "") String query
    ) {
        String pattern = "%" + query.trim().toLowerCase() + "%";
        return jdbc.queryForList(
            """
            SELECT id, patient_number, full_name, date_of_birth, sex, phone, email, address,
                   consent_given, abha_address, abha_number_masked, abha_link_status,
                   abha_consent_given, abha_consent_at, abha_linked_at, created_at
            FROM patients
            WHERE tenant_id = ? AND deleted_at IS NULL
              AND (? = '' OR lower(full_name) LIKE ? OR lower(patient_number) LIKE ? OR phone LIKE ?)
            ORDER BY created_at DESC
            LIMIT 100
            """,
            principal.tenantId(), query.trim().toLowerCase(), pattern, pattern, "%" + query.trim() + "%"
        );
    }

    @PostMapping
    public Map<String, Object> create(
        @AuthenticationPrincipal LabCarePrincipal principal,
        @Valid @RequestBody CreatePatientRequest request
    ) {
        Integer duplicates = jdbc.queryForObject(
            """
            SELECT COUNT(*) FROM patients
            WHERE tenant_id = ? AND deleted_at IS NULL
              AND (
                (phone IS NOT NULL AND CAST(? AS text) IS NOT NULL AND phone = CAST(? AS text))
                OR (email IS NOT NULL AND CAST(? AS text) IS NOT NULL AND lower(email) = lower(CAST(? AS text)))
              )
            """,
            Integer.class,
            principal.tenantId(),
            request.phone(), request.phone(),
            request.email(), request.email()
        );
        if (duplicates != null && duplicates > 0) {
            throw new IllegalArgumentException("A patient already exists with this phone number or email address");
        }
        long sequence = jdbc.queryForObject(
            "SELECT COUNT(*) FROM patients WHERE tenant_id = ?",
            Long.class,
            principal.tenantId()
        );
        String patientNumber = "PAT-" + String.format("%06d", sequence + 1);
        UUID id = jdbc.queryForObject(
            """
            INSERT INTO patients(tenant_id, branch_id, patient_number, full_name, date_of_birth, sex, phone, email, address, consent_given)
            VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
            RETURNING id
            """,
            UUID.class,
            principal.tenantId(), principal.branchId(), patientNumber, request.fullName().trim(),
            request.dateOfBirth(), request.sex(), request.phone(), request.email(), request.address(),
            Boolean.TRUE.equals(request.consentGiven())
        );
        return Map.of("id", id.toString(), "patientNumber", patientNumber);
    }

    @DeleteMapping("/{id}")
    public Map<String, Object> delete(
        @AuthenticationPrincipal LabCarePrincipal principal,
        @PathVariable UUID id
    ) {
        int updated = jdbc.update(
            "UPDATE patients SET deleted_at = CURRENT_TIMESTAMP WHERE id = ? AND tenant_id = ?",
            id, principal.tenantId()
        );
        if (updated == 0) throw new EntityNotFoundException("Patient not found");
        return Map.of("deleted", true);
    }

    @PutMapping("/{id}")
    public Map<String, Object> update(
        @AuthenticationPrincipal LabCarePrincipal principal,
        @PathVariable UUID id,
        @Valid @RequestBody CreatePatientRequest request
    ) {
        int updated = jdbc.update(
            """
            UPDATE patients
            SET full_name = ?, date_of_birth = ?, sex = ?, phone = ?, email = ?, address = ?, consent_given = ?, updated_at = CURRENT_TIMESTAMP
            WHERE id = ? AND tenant_id = ? AND deleted_at IS NULL
            """,
            request.fullName().trim(), request.dateOfBirth(), request.sex(), request.phone(),
            request.email(), request.address(), Boolean.TRUE.equals(request.consentGiven()), id, principal.tenantId()
        );
        if (updated == 0) throw new EntityNotFoundException("Patient not found");
        return Map.of("updated", true);
    }

    @GetMapping("/{id}/abha")
    public Map<String, Object> getAbhaStatus(
        @AuthenticationPrincipal LabCarePrincipal principal,
        @PathVariable UUID id
    ) {
        var rows = jdbc.queryForList(
            """
            SELECT id, patient_number, full_name, abha_address, abha_number_masked,
                   abha_link_status, abha_consent_given, abha_consent_at, abha_linked_at
            FROM patients
            WHERE id = ? AND tenant_id = ? AND deleted_at IS NULL
            """,
            id, principal.tenantId()
        );
        if (rows.isEmpty()) throw new EntityNotFoundException("Patient not found");

        var events = jdbc.queryForList(
            """
            SELECT e.id, e.correlation_id, e.event_type, e.status, e.mode, e.created_at,
                   u.full_name AS actor_name
            FROM patient_abha_events e
            LEFT JOIN users u ON u.id = e.actor_id
            WHERE e.tenant_id = ? AND e.patient_id = ?
            ORDER BY e.created_at DESC
            LIMIT 15
            """,
            principal.tenantId(), id
        );

        Map<String, Object> response = new LinkedHashMap<>();
        response.put("patient", rows.get(0));
        response.put("events", events);
        response.put("mode", abhaAdapter.mode());
        response.put("productionBlocked", abhaAdapter.isProductionBlocked());
        response.put("healthRecordAutoShare", false);
        return response;
    }

    @PostMapping("/{id}/abha/initiate")
    @Transactional
    public Map<String, Object> initiateAbha(
        @AuthenticationPrincipal LabCarePrincipal principal,
        @PathVariable UUID id,
        @Valid @RequestBody AbhaInitiateRequest request
    ) throws Exception {
        ensurePatientExists(principal.tenantId(), id);
        if (!Boolean.TRUE.equals(request.consentGiven())) {
            throw new IllegalArgumentException("Explicit patient consent is required before initiating ABHA linking");
        }
        String correlationId = "ABDM-" + UUID.randomUUID().toString().substring(0, 12).toUpperCase();
        String flow = (request.flowType() == null || request.flowType().isBlank())
            ? "ABHA_DISCOVERY"
            : request.flowType().trim().toUpperCase();
        Map<String, Object> result = abhaAdapter.initiateChallenge(request.abhaIdentifier(), flow, correlationId);

        recordAbhaEvent(principal, id, correlationId, "INITIATED", "PENDING", Map.of(
            "flowType", flow,
            "maskedIdentifier", result.get("maskedIdentifier")
        ));
        return result;
    }

    @PostMapping("/{id}/abha/verify")
    @Transactional
    public Map<String, Object> verifyAbha(
        @AuthenticationPrincipal LabCarePrincipal principal,
        @PathVariable UUID id,
        @Valid @RequestBody AbhaVerifyRequest request
    ) throws Exception {
        ensurePatientExists(principal.tenantId(), id);
        if (!Boolean.TRUE.equals(request.consentGiven())) {
            throw new IllegalArgumentException("Explicit patient consent is required to link ABHA");
        }
        String correlationId = (request.correlationId() == null || request.correlationId().isBlank())
            ? "ABDM-" + UUID.randomUUID().toString().substring(0, 12).toUpperCase()
            : request.correlationId().trim();

        Map<String, Object> verified;
        try {
            verified = abhaAdapter.verifyChallenge(request.abhaIdentifier(), request.verificationCode(), correlationId);
        } catch (RuntimeException ex) {
            jdbc.update(
                "UPDATE patients SET abha_link_status = 'FAILED', updated_at = CURRENT_TIMESTAMP WHERE id = ? AND tenant_id = ?",
                id, principal.tenantId()
            );
            recordAbhaEvent(principal, id, correlationId, "VERIFICATION_FAILED", "FAILED", Map.of(
                "maskedIdentifier", abhaAdapter.maskIdentifier(request.abhaIdentifier()),
                "reason", ex.getMessage()
            ));
            throw ex;
        }

        String referenceHash = String.valueOf(verified.get("referenceHash"));
        Integer duplicateCount = jdbc.queryForObject(
            """
            SELECT COUNT(*) FROM patients
            WHERE tenant_id = ? AND abha_reference_hash = ? AND id <> ? AND deleted_at IS NULL
            """,
            Integer.class, principal.tenantId(), referenceHash, id
        );
        if (duplicateCount != null && duplicateCount > 0) {
            recordAbhaEvent(principal, id, correlationId, "DUPLICATE_BLOCKED", "FAILED", Map.of(
                "maskedIdentifier", verified.get("maskedNumber")
            ));
            throw new ConflictException("This ABHA identity is already linked to another patient in this laboratory");
        }

        jdbc.update(
            """
            UPDATE patients
            SET abha_address = ?,
                abha_number_masked = ?,
                abha_reference_hash = ?,
                abha_link_status = 'LINKED',
                abha_consent_given = TRUE,
                abha_consent_at = CURRENT_TIMESTAMP,
                abha_linked_at = CURRENT_TIMESTAMP,
                updated_at = CURRENT_TIMESTAMP
            WHERE id = ? AND tenant_id = ? AND deleted_at IS NULL
            """,
            verified.get("abhaAddress"), verified.get("maskedNumber"), referenceHash, id, principal.tenantId()
        );

        recordAbhaEvent(principal, id, correlationId, "LINKED", "LINKED", Map.of(
            "maskedIdentifier", verified.get("maskedNumber"),
            "abhaAddress", verified.get("abhaAddress")
        ));

        Map<String, Object> response = new LinkedHashMap<>();
        response.put("patientId", id.toString());
        response.put("status", "LINKED");
        response.put("abhaAddress", verified.get("abhaAddress"));
        response.put("abhaNumberMasked", verified.get("maskedNumber"));
        response.put("correlationId", correlationId);
        response.put("mode", abhaAdapter.mode());
        response.put("healthRecordAutoShare", false);
        return response;
    }

    @PostMapping("/{id}/abha/decline")
    @Transactional
    public Map<String, Object> declineAbha(
        @AuthenticationPrincipal LabCarePrincipal principal,
        @PathVariable UUID id,
        @RequestBody(required = false) AbhaDeclineRequest request
    ) throws Exception {
        ensurePatientExists(principal.tenantId(), id);
        String correlationId = "ABDM-" + UUID.randomUUID().toString().substring(0, 12).toUpperCase();
        jdbc.update(
            """
            UPDATE patients
            SET abha_link_status = 'DECLINED',
                abha_consent_given = FALSE,
                updated_at = CURRENT_TIMESTAMP
            WHERE id = ? AND tenant_id = ? AND deleted_at IS NULL
            """,
            id, principal.tenantId()
        );
        String reason = request == null || request.reason() == null || request.reason().isBlank()
            ? "Patient opted for normal registration without ABHA"
            : request.reason().trim();
        recordAbhaEvent(principal, id, correlationId, "DECLINED", "DECLINED", Map.of("reason", reason));
        return Map.of("patientId", id.toString(), "status", "DECLINED", "correlationId", correlationId);
    }

    private void ensurePatientExists(UUID tenantId, UUID patientId) {
        Integer count = jdbc.queryForObject(
            "SELECT COUNT(*) FROM patients WHERE id = ? AND tenant_id = ? AND deleted_at IS NULL",
            Integer.class, patientId, tenantId
        );
        if (count == null || count == 0) {
            throw new EntityNotFoundException("Patient not found");
        }
    }

    private void recordAbhaEvent(
        LabCarePrincipal principal,
        UUID patientId,
        String correlationId,
        String eventType,
        String status,
        Map<String, Object> details
    ) throws Exception {
        String json = objectMapper.writeValueAsString(details);
        jdbc.update(
            """
            INSERT INTO patient_abha_events(tenant_id, patient_id, correlation_id, event_type, status, mode, details, actor_id)
            VALUES (?, ?, ?, ?, ?, ?, CAST(? AS jsonb), ?)
            """,
            principal.tenantId(), patientId, correlationId, eventType, status, abhaAdapter.mode(), json, principal.userId()
        );
        jdbc.update(
            """
            INSERT INTO audit_logs(tenant_id, user_id, action, entity_type, entity_id, details)
            VALUES (?, ?, ?, 'PATIENT_ABHA', ?, CAST(? AS jsonb))
            """,
            principal.tenantId(), principal.userId(), "ABHA_" + eventType, patientId, json
        );
    }
}