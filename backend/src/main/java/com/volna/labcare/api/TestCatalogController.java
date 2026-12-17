package com.volna.labcare.api;

import com.volna.labcare.security.LabCarePrincipal;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.PositiveOrZero;
import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/tests")
public class TestCatalogController {

    private final JdbcTemplate jdbc;

    public TestCatalogController(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public record CreateTestRequest(
        @NotBlank String code,
        @NotBlank String name,
        String specimenType,
        Integer turnaroundHours,
        @PositiveOrZero BigDecimal price
    ) {}

    @GetMapping
    public List<Map<String, Object>> list(@AuthenticationPrincipal LabCarePrincipal principal) {
        return jdbc.queryForList(
            "SELECT id, code, name, specimen_type, turnaround_hours, price, active FROM tests WHERE tenant_id = ? AND deleted_at IS NULL ORDER BY name",
            principal.tenantId()
        );
    }

    @PostMapping
    public Map<String, Object> create(
        @AuthenticationPrincipal LabCarePrincipal principal,
        @Valid @RequestBody CreateTestRequest request
    ) {
        UUID id = jdbc.queryForObject(
            """
            INSERT INTO tests(tenant_id, code, name, specimen_type, turnaround_hours, price)
            VALUES (?, upper(?), ?, ?, ?, ?)
            RETURNING id
            """,
            UUID.class,
            principal.tenantId(), request.code().trim(), request.name().trim(),
            request.specimenType(), request.turnaroundHours(),
            request.price() == null ? BigDecimal.ZERO : request.price()
        );
        return Map.of("id", id.toString());
    }

    @PutMapping("/{id}")
    public Map<String, Object> update(
        @AuthenticationPrincipal LabCarePrincipal principal,
        @PathVariable java.util.UUID id,
        @Valid @RequestBody CreateTestRequest request
    ) {
        int updated = jdbc.update(
            """
            UPDATE tests
            SET code = upper(?), name = ?, specimen_type = ?, turnaround_hours = ?, price = ?, updated_at = CURRENT_TIMESTAMP
            WHERE id = ? AND tenant_id = ? AND deleted_at IS NULL
            """,
            request.code().trim(), request.name().trim(), request.specimenType(), request.turnaroundHours(),
            request.price() == null ? java.math.BigDecimal.ZERO : request.price(),
            id, principal.tenantId()
        );
        if (updated == 0) throw new jakarta.persistence.EntityNotFoundException("Test not found");
        return Map.of("updated", true);
    }

    @DeleteMapping("/{id}")
    public Map<String, Object> delete(
        @AuthenticationPrincipal LabCarePrincipal principal,
        @PathVariable java.util.UUID id
    ) {
        int updated = jdbc.update(
            "UPDATE tests SET deleted_at = CURRENT_TIMESTAMP WHERE id = ? AND tenant_id = ?",
            id, principal.tenantId()
        );
        if (updated == 0) throw new jakarta.persistence.EntityNotFoundException("Test not found");
        return Map.of("deleted", true);
    }
}
