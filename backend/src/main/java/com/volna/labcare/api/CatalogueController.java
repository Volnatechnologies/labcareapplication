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
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/catalogue")
public class CatalogueController {

    private final JdbcTemplate jdbc;

    public CatalogueController(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public record ParameterRequest(
        UUID testId, @NotBlank String name, String unit, Integer decimalPlaces, Integer sortOrder
    ) {}

    public record CompositeRequest(
        @NotBlank String code, @NotBlank String name,
        @PositiveOrZero BigDecimal price, List<UUID> testIds
    ) {}
    public record ReferenceRangeRequest(
        UUID parameterId, String sex, Integer ageMinMonths, Integer ageMaxMonths,
        BigDecimal lowValue, BigDecimal highValue, String textualRange
    ) {}

    @GetMapping("/parameters/{testId}")
    public List<Map<String, Object>> parameters(
        @AuthenticationPrincipal LabCarePrincipal principal,
        @org.springframework.web.bind.annotation.PathVariable UUID testId
    ) {
        return jdbc.queryForList(
            """
            SELECT tp.id, tp.name, tp.unit, tp.decimal_places, tp.sort_order,
                   rr.sex AS range_sex, rr.age_min_months, rr.age_max_months,
                   rr.low_value, rr.high_value, rr.textual_range
            FROM tests t
            JOIN test_parameters tp ON tp.test_id = t.id
            LEFT JOIN reference_ranges rr ON rr.parameter_id = tp.id
            WHERE t.id = ? AND t.tenant_id = ?
            ORDER BY tp.sort_order, rr.sex, rr.age_min_months
            """,
            testId, principal.tenantId()
        );
    }

    @PostMapping("/reference-ranges")
    public Map<String, Object> createReferenceRange(
        @AuthenticationPrincipal LabCarePrincipal principal,
        @Valid @RequestBody ReferenceRangeRequest request
    ) {
        jdbc.queryForObject(
            """
            SELECT tp.id FROM test_parameters tp
            JOIN tests t ON t.id = tp.test_id
            WHERE tp.id = ? AND t.tenant_id = ?
            """,
            UUID.class, request.parameterId(), principal.tenantId()
        );
        if (request.lowValue() == null && request.highValue() == null &&
            (request.textualRange() == null || request.textualRange().isBlank())) {
            throw new IllegalArgumentException("Specify numeric or textual reference range limits");
        }
        if (request.lowValue() != null && request.highValue() != null &&
            request.lowValue().compareTo(request.highValue()) > 0) {
            throw new IllegalArgumentException("Reference range lower limit cannot exceed upper limit");
        }
        if (request.ageMinMonths() != null && request.ageMaxMonths() != null &&
            request.ageMinMonths() > request.ageMaxMonths()) {
            throw new IllegalArgumentException("Minimum age cannot exceed maximum age");
        }
        UUID id = jdbc.queryForObject(
            """
            INSERT INTO reference_ranges(parameter_id, sex, age_min_months, age_max_months,
                                          low_value, high_value, textual_range)
            VALUES (?, ?, ?, ?, ?, ?, ?) RETURNING id
            """,
            UUID.class, request.parameterId(), request.sex(), request.ageMinMonths(),
            request.ageMaxMonths(), request.lowValue(), request.highValue(), request.textualRange()
        );
        return Map.of("id", id.toString());
    }

    @PostMapping("/parameters")
    public Map<String, Object> createParameter(
        @AuthenticationPrincipal LabCarePrincipal principal,
        @Valid @RequestBody ParameterRequest request
    ) {
        jdbc.queryForObject(
            "SELECT id FROM tests WHERE id = ? AND tenant_id = ?", UUID.class,
            request.testId(), principal.tenantId()
        );
        UUID id = jdbc.queryForObject(
            "INSERT INTO test_parameters(test_id, name, unit, decimal_places, sort_order) VALUES (?, ?, ?, ?, ?) RETURNING id",
            UUID.class,
            request.testId(), request.name(), request.unit(),
            request.decimalPlaces() == null ? 2 : request.decimalPlaces(),
            request.sortOrder() == null ? 0 : request.sortOrder()
        );
        return Map.of("id", id.toString());
    }

    @PostMapping("/profiles")
    public Map<String, Object> createProfile(
        @AuthenticationPrincipal LabCarePrincipal principal,
        @Valid @RequestBody CompositeRequest request
    ) {
        UUID id = jdbc.queryForObject(
            "INSERT INTO test_profiles(tenant_id, code, name, price) VALUES (?, upper(?), ?, ?) RETURNING id",
            UUID.class, principal.tenantId(), request.code(), request.name(), request.price()
        );
        if (request.testIds() != null) {
            for (UUID testId : request.testIds()) {
                jdbc.update("INSERT INTO profile_tests(profile_id, test_id) VALUES (?, ?)", id, testId);
            }
        }
        return Map.of("id", id.toString());
    }

    @GetMapping("/profiles")
    public List<Map<String, Object>> profiles(@AuthenticationPrincipal LabCarePrincipal principal) {
        return jdbc.queryForList(
            "SELECT id, code, name, price, active FROM test_profiles WHERE tenant_id = ? AND deleted_at IS NULL ORDER BY name",
            principal.tenantId()
        );
    }

    @PostMapping("/packages")
    public Map<String, Object> createPackage(
        @AuthenticationPrincipal LabCarePrincipal principal,
        @Valid @RequestBody CompositeRequest request
    ) {
        UUID id = jdbc.queryForObject(
            "INSERT INTO test_packages(tenant_id, code, name, price) VALUES (?, upper(?), ?, ?) RETURNING id",
            UUID.class, principal.tenantId(), request.code(), request.name(), request.price()
        );
        if (request.testIds() != null) {
            for (UUID testId : request.testIds()) {
                jdbc.update("INSERT INTO package_tests(package_id, test_id) VALUES (?, ?)", id, testId);
            }
        }
        return Map.of("id", id.toString());
    }

    @GetMapping("/packages")
    public List<Map<String, Object>> packages(@AuthenticationPrincipal LabCarePrincipal principal) {
        return jdbc.queryForList(
            "SELECT id, code, name, price, active FROM test_packages WHERE tenant_id = ? AND deleted_at IS NULL ORDER BY name",
            principal.tenantId()
        );
    }
}
