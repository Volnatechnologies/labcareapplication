package com.volna.labcare.api;

import com.volna.labcare.security.LabCarePrincipal;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/doctors")
public class DoctorController {

    private final JdbcTemplate jdbc;

    public DoctorController(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public record CreateDoctorRequest(
        @NotBlank String name,
        String registrationNumber,
        String specialization,
        String clinicName,
        String phone,
        String email,
        BigDecimal commissionPercent
    ) {}

    @GetMapping
    public List<Map<String, Object>> list(@AuthenticationPrincipal LabCarePrincipal principal) {
        return jdbc.queryForList(
            "SELECT id, name, registration_number, specialization, clinic_name, phone, email, active FROM doctors WHERE tenant_id = ? AND deleted_at IS NULL ORDER BY name",
            principal.tenantId()
        );
    }

    @PostMapping
    public Map<String, Object> create(
        @AuthenticationPrincipal LabCarePrincipal principal,
        @Valid @RequestBody CreateDoctorRequest request
    ) {
        UUID id = jdbc.queryForObject(
            """
            INSERT INTO doctors(tenant_id, name, registration_number, specialization, clinic_name, phone, email, commission_percent)
            VALUES (?, ?, ?, ?, ?, ?, ?, ?)
            RETURNING id
            """,
            UUID.class,
            principal.tenantId(), request.name().trim(), request.registrationNumber(),
            request.specialization(), request.clinicName(), request.phone(), request.email(),
            request.commissionPercent() == null ? BigDecimal.ZERO : request.commissionPercent()
        );
        return Map.of("id", id.toString());
    }
}
