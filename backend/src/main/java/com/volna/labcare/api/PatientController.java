package com.volna.labcare.api;

import com.volna.labcare.security.LabCarePrincipal;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/patients")
public class PatientController {

    private final JdbcTemplate jdbc;

    public PatientController(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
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

    @GetMapping
    public List<Map<String, Object>> search(
        @AuthenticationPrincipal LabCarePrincipal principal,
        @RequestParam(required = false, defaultValue = "") String query
    ) {
        String pattern = "%" + query.trim().toLowerCase() + "%";
        return jdbc.queryForList(
            """
            SELECT id, patient_number, full_name, date_of_birth, sex, phone, email, consent_given, created_at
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
        if (updated == 0) throw new jakarta.persistence.EntityNotFoundException("Patient not found");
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
        if (updated == 0) throw new jakarta.persistence.EntityNotFoundException("Patient not found");
        return Map.of("updated", true);
    }
}
