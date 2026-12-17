package com.volna.labcare.api;

import com.volna.labcare.security.LabCarePrincipal;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Future;
import jakarta.validation.constraints.NotBlank;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api")
public class AppointmentController {

    private final JdbcTemplate jdbc;

    public AppointmentController(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public record AppointmentRequest(
        UUID patientId,
        @Future OffsetDateTime appointmentAt,
        @NotBlank String type,
        String notes
    ) {}

    public record HomeCollectionRequest(
        UUID patientId,
        UUID appointmentId,
        @NotBlank String address,
        @Future OffsetDateTime scheduledAt
    ) {}

    @GetMapping("/appointments")
    public List<Map<String, Object>> appointments(@AuthenticationPrincipal LabCarePrincipal principal) {
        return jdbc.queryForList(
            """
            SELECT a.id, a.appointment_at, a.type, a.status, a.notes, p.full_name AS patient_name
            FROM appointments a JOIN patients p ON p.id = a.patient_id
            WHERE a.tenant_id = ? ORDER BY a.appointment_at
            """,
            principal.tenantId()
        );
    }

    @PostMapping("/appointments")
    public Map<String, Object> create(
        @AuthenticationPrincipal LabCarePrincipal principal,
        @Valid @RequestBody AppointmentRequest request
    ) {
        UUID id = jdbc.queryForObject(
            "INSERT INTO appointments(tenant_id, branch_id, patient_id, appointment_at, type, notes, created_by) VALUES (?, ?, ?, ?, ?, ?, ?) RETURNING id",
            UUID.class, principal.tenantId(), principal.branchId(), request.patientId(),
            request.appointmentAt(), request.type(), request.notes(), principal.userId()
        );
        return Map.of("id", id.toString());
    }

    @PatchMapping("/appointments/{id}/cancel")
    public Map<String, Object> cancel(
        @AuthenticationPrincipal LabCarePrincipal principal,
        @PathVariable UUID id
    ) {
        int updated = jdbc.update(
            "UPDATE appointments SET status = 'CANCELLED', updated_at = CURRENT_TIMESTAMP WHERE id = ? AND tenant_id = ?",
            id, principal.tenantId()
        );
        if (updated == 0) throw new jakarta.persistence.EntityNotFoundException("Appointment not found");
        return Map.of("status", "CANCELLED");
    }

    @PostMapping("/home-collections")
    public Map<String, Object> createHomeCollection(
        @AuthenticationPrincipal LabCarePrincipal principal,
        @Valid @RequestBody HomeCollectionRequest request
    ) {
        UUID id = jdbc.queryForObject(
            "INSERT INTO home_collections(tenant_id, branch_id, patient_id, appointment_id, address, scheduled_at) VALUES (?, ?, ?, ?, ?, ?) RETURNING id",
            UUID.class, principal.tenantId(), principal.branchId(), request.patientId(),
            request.appointmentId(), request.address(), request.scheduledAt()
        );
        return Map.of("id", id.toString());
    }

    @GetMapping("/home-collections")
    public List<Map<String, Object>> homeCollections(@AuthenticationPrincipal LabCarePrincipal principal) {
        return jdbc.queryForList(
            """
            SELECT h.id, h.address, h.scheduled_at, h.status, p.full_name AS patient_name
            FROM home_collections h JOIN patients p ON p.id = h.patient_id
            WHERE h.tenant_id = ? ORDER BY h.scheduled_at
            """,
            principal.tenantId()
        );
    }
}
