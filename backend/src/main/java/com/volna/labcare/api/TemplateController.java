package com.volna.labcare.api;

import com.volna.labcare.security.LabCarePrincipal;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/administration/report-templates")
public class TemplateController {

    private final JdbcTemplate jdbc;
    private final ObjectMapper objectMapper = new ObjectMapper();

    public TemplateController(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public record TemplateRequest(
        @NotBlank String name,
        String department,
        Map<String, Object> configuration,
        boolean isDefault
    ) {}

    @GetMapping
    public List<Map<String, Object>> list(@AuthenticationPrincipal LabCarePrincipal principal) {
        return jdbc.queryForList(
            """
            SELECT id, name, department, template_json, version_number, is_default, active, created_at, updated_at
            FROM report_templates
            WHERE tenant_id = ? AND active = true
            ORDER BY is_default DESC, name
            """,
            principal.tenantId()
        );
    }

    @PostMapping
    @Transactional
    public Map<String, Object> create(
        @AuthenticationPrincipal LabCarePrincipal principal,
        @Valid @RequestBody TemplateRequest request
    ) throws Exception {
        if (request.isDefault()) {
            jdbc.update("UPDATE report_templates SET is_default = false WHERE tenant_id = ?", principal.tenantId());
        }
        UUID id = jdbc.queryForObject(
            """
            INSERT INTO report_templates(
                tenant_id, name, department, template_json, is_default, created_by
            ) VALUES (?, ?, ?, CAST(? AS jsonb), ?, ?) RETURNING id
            """,
            UUID.class,
            principal.tenantId(), request.name().trim(), request.department(),
            json(request.configuration()),
            request.isDefault(), principal.userId()
        );
        return Map.of("id", id.toString(), "versionNumber", 1);
    }

    @PutMapping("/{templateId}")
    @Transactional
    public Map<String, Object> update(
        @AuthenticationPrincipal LabCarePrincipal principal,
        @PathVariable UUID templateId,
        @Valid @RequestBody TemplateRequest request
    ) throws Exception {
        Integer previousVersion = jdbc.queryForObject(
            "SELECT version_number FROM report_templates WHERE id = ? AND tenant_id = ?",
            Integer.class, templateId, principal.tenantId()
        );
        if (request.isDefault()) {
            jdbc.update("UPDATE report_templates SET is_default = false WHERE tenant_id = ?", principal.tenantId());
        }
        int updated = jdbc.update(
            """
            UPDATE report_templates
            SET name = ?, department = ?, template_json = CAST(? AS jsonb),
                version_number = ?, is_default = ?, updated_at = CURRENT_TIMESTAMP
            WHERE id = ? AND tenant_id = ?
            """,
            request.name().trim(), request.department(),
            json(request.configuration()),
            previousVersion + 1, request.isDefault(), templateId, principal.tenantId()
        );
        if (updated == 0) throw new jakarta.persistence.EntityNotFoundException("Report template not found");
        return Map.of("updated", true, "versionNumber", previousVersion + 1);
    }

    private String json(Map<String, Object> configuration) throws Exception {
        return objectMapper.writeValueAsString(configuration == null ? Map.of() : configuration);
    }
}
