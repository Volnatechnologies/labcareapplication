package com.volna.labcare.api;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.volna.labcare.security.LabCarePrincipal;
import jakarta.persistence.EntityNotFoundException;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Pattern;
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

    private static final Pattern HTML_TAG_PATTERN = Pattern.compile("<\\s*/?\\s*[a-zA-Z][^>]*>");

    private final JdbcTemplate jdbc;
    private final ObjectMapper objectMapper = new ObjectMapper();

    public TemplateController(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public record TemplateRequest(
        @NotBlank String name,
        String department,
        Map<String, Object> configuration,
        boolean isDefault,
        String themeKey
    ) {}

    @GetMapping
    @Transactional
    public List<?> list(@AuthenticationPrincipal LabCarePrincipal principal) throws Exception {
        ensureBuiltInThemes(principal.tenantId(), principal.userId());
        return jdbc.queryForList(
            """
            SELECT id, name, department, template_json::text AS template_json, version_number, is_default,
                   active, theme_key, base_theme_key, is_built_in, created_at, updated_at
            FROM report_templates
            WHERE tenant_id = ? AND active = true
            ORDER BY is_default DESC, is_built_in DESC, name ASC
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
        String cleanName = sanitizeText(request.name(), "Template name");
        String cleanDept = sanitizeText(request.department(), "Department");
        Map<String, Object> config = sanitizeConfig(request.configuration());
        String themeKey = resolveThemeKey(request.themeKey(), config);

        if (request.isDefault()) {
            jdbc.update("UPDATE report_templates SET is_default = false WHERE tenant_id = ?", principal.tenantId());
        }
        UUID id = jdbc.queryForObject(
            """
            INSERT INTO report_templates(
                tenant_id, name, department, template_json, is_default,
                theme_key, base_theme_key, is_built_in, created_by
            ) VALUES (?, ?, ?, CAST(? AS jsonb), ?, ?, ?, FALSE, ?)
            RETURNING id
            """,
            UUID.class,
            principal.tenantId(), cleanName, cleanDept,
            json(config), request.isDefault(), themeKey, themeKey, principal.userId()
        );
        return Map.of("id", id.toString(), "versionNumber", 1, "themeKey", themeKey);
    }

    @PutMapping("/{templateId}")
    @Transactional
    public Map<String, Object> update(
        @AuthenticationPrincipal LabCarePrincipal principal,
        @PathVariable UUID templateId,
        @Valid @RequestBody TemplateRequest request
    ) throws Exception {
        var rows = jdbc.queryForList(
            "SELECT version_number, theme_key, base_theme_key FROM report_templates WHERE id = ? AND tenant_id = ? AND active = true",
            templateId, principal.tenantId()
        );
        if (rows.isEmpty()) {
            throw new EntityNotFoundException("Report template not found");
        }
        int previousVersion = ((Number) rows.get(0).get("version_number")).intValue();
        String existingThemeKey = rows.get(0).get("theme_key") == null ? null : String.valueOf(rows.get(0).get("theme_key"));

        String cleanName = sanitizeText(request.name(), "Template name");
        String cleanDept = sanitizeText(request.department(), "Department");
        Map<String, Object> config = sanitizeConfig(request.configuration());
        String themeKey = request.themeKey() != null && !request.themeKey().isBlank()
            ? request.themeKey().trim().toLowerCase(Locale.ROOT)
            : (existingThemeKey != null ? existingThemeKey : resolveThemeKey(null, config));

        if (request.isDefault()) {
            jdbc.update("UPDATE report_templates SET is_default = false WHERE tenant_id = ?", principal.tenantId());
        }
        int updated = jdbc.update(
            """
            UPDATE report_templates
            SET name = ?, department = ?, template_json = CAST(? AS jsonb),
                version_number = ?, is_default = ?, theme_key = ?,
                updated_at = CURRENT_TIMESTAMP
            WHERE id = ? AND tenant_id = ?
            """,
            cleanName, cleanDept, json(config),
            previousVersion + 1, request.isDefault(), themeKey,
            templateId, principal.tenantId()
        );
        if (updated == 0) {
            throw new EntityNotFoundException("Report template not found");
        }
        return Map.of("updated", true, "versionNumber", previousVersion + 1, "themeKey", themeKey);
    }

    @PostMapping("/{templateId}/duplicate")
    @Transactional
    public Map<String, Object> duplicate(
        @AuthenticationPrincipal LabCarePrincipal principal,
        @PathVariable UUID templateId
    ) {
        var rows = jdbc.queryForList(
            """
            SELECT name, department, template_json::text AS template_json, theme_key, base_theme_key
            FROM report_templates
            WHERE id = ? AND tenant_id = ? AND active = true
            """,
            templateId, principal.tenantId()
        );
        if (rows.isEmpty()) {
            throw new EntityNotFoundException("Report template not found");
        }
        var src = rows.get(0);
        String baseName = String.valueOf(src.get("name"));
        String candidate = baseName + " (Copy)";
        int suffix = 2;
        while (nameExists(principal.tenantId(), candidate)) {
            candidate = baseName + " (Copy " + suffix + ")";
            suffix++;
        }
        String themeKey = src.get("theme_key") == null ? "modern_teal" : String.valueOf(src.get("theme_key"));
        String baseThemeKey = src.get("base_theme_key") == null ? themeKey : String.valueOf(src.get("base_theme_key"));

        UUID newId = jdbc.queryForObject(
            """
            INSERT INTO report_templates(
                tenant_id, name, department, template_json, version_number,
                is_default, active, theme_key, base_theme_key, is_built_in, created_by
            ) VALUES (?, ?, ?, CAST(? AS jsonb), 1, FALSE, TRUE, ?, ?, FALSE, ?)
            RETURNING id
            """,
            UUID.class,
            principal.tenantId(), candidate, src.get("department"), src.get("template_json"),
            themeKey, baseThemeKey, principal.userId()
        );
        return Map.of("id", newId.toString(), "name", candidate, "versionNumber", 1);
    }

    @PostMapping("/{templateId}/reset")
    @Transactional
    public Map<String, Object> resetToBuiltIn(
        @AuthenticationPrincipal LabCarePrincipal principal,
        @PathVariable UUID templateId
    ) throws Exception {
        var rows = jdbc.queryForList(
            """
            SELECT version_number, theme_key, base_theme_key
            FROM report_templates
            WHERE id = ? AND tenant_id = ? AND active = true
            """,
            templateId, principal.tenantId()
        );
        if (rows.isEmpty()) {
            throw new EntityNotFoundException("Report template not found");
        }
        var row = rows.get(0);
        int prevVersion = ((Number) row.get("version_number")).intValue();
        String baseKey = row.get("base_theme_key") != null
            ? String.valueOf(row.get("base_theme_key"))
            : (row.get("theme_key") != null ? String.valueOf(row.get("theme_key")) : "modern_teal");

        Map<String, Object> defaultConfig = builtInConfiguration(baseKey);
        jdbc.update(
            """
            UPDATE report_templates
            SET template_json = CAST(? AS jsonb),
                version_number = ?,
                theme_key = ?,
                updated_at = CURRENT_TIMESTAMP
            WHERE id = ? AND tenant_id = ?
            """,
            json(defaultConfig), prevVersion + 1, baseKey, templateId, principal.tenantId()
        );
        return Map.of("reset", true, "versionNumber", prevVersion + 1, "themeKey", baseKey);
    }

    public void ensureBuiltInThemes(UUID tenantId, UUID userId) throws Exception {
        Integer existingDefaults = jdbc.queryForObject(
            "SELECT COUNT(*) FROM report_templates WHERE tenant_id = ? AND active = true AND is_default = true",
            Integer.class, tenantId
        );
        boolean setModernTealDefault = existingDefaults == null || existingDefaults == 0;

        insertBuiltInIfMissing(tenantId, userId, "Classic clinical", "classic_clinical", false);
        insertBuiltInIfMissing(tenantId, userId, "Modern teal", "modern_teal", setModernTealDefault);
        insertBuiltInIfMissing(tenantId, userId, "Minimal monochrome", "minimal_monochrome", false);
        insertBuiltInIfMissing(tenantId, userId, "Diagnostic blue", "diagnostic_blue", false);
    }

    private void insertBuiltInIfMissing(
        UUID tenantId,
        UUID userId,
        String name,
        String themeKey,
        boolean isDefault
    ) throws Exception {
        jdbc.update(
            """
            INSERT INTO report_templates(
                tenant_id, name, department, template_json, version_number,
                is_default, active, theme_key, base_theme_key, is_built_in, created_by
            ) VALUES (?, ?, 'All Departments', CAST(? AS jsonb), 1, ?, TRUE, ?, ?, TRUE, ?)
            ON CONFLICT (tenant_id, name) DO NOTHING
            """,
            tenantId, name, json(builtInConfiguration(themeKey)), isDefault, themeKey, themeKey, userId
        );
    }

    public static Map<String, Object> builtInConfiguration(String themeKey) {
        String key = themeKey == null ? "modern_teal" : themeKey.trim().toLowerCase(Locale.ROOT);
        Map<String, Object> style = new LinkedHashMap<>();
        style.put("themeKey", key);
        style.put("marginTopMm", 12.7);
        style.put("marginRightMm", 12.7);
        style.put("marginBottomMm", 14.0);
        style.put("marginLeftMm", 12.7);
        style.put("reportTitle", "LABORATORY REPORT");
        style.put("headerText", "");
        style.put("reportSubtitle", "Advanced Pathology & Clinical Laboratory");
        style.put("accreditationText", "ISO 15189 Accredited");
        style.put("footerText", "This is a computer generated report and does not require a physical signature.");
        style.put("signatureAlignment", "RIGHT");
        style.put("technicianName", "Lab Technician");
        style.put("technicianTitle", "Laboratory Technician");
        style.put("showRemarkColumn", true);
        style.put("showQrCode", true);
        style.put("showInterpretation", true);
        style.put("showTechnicianSignatory", true);

        switch (key) {
            case "classic_clinical" -> {
                style.put("fontFamily", "Times");
                style.put("fontSize", 9.5);
                style.put("accentColor", "#1E3A5F");
                style.put("tableHeaderColor", "#2C3E50");
                style.put("patientColumns", 2);
            }
            case "minimal_monochrome" -> {
                style.put("fontFamily", "Helvetica");
                style.put("fontSize", 9.0);
                style.put("accentColor", "#111827");
                style.put("tableHeaderColor", "#1F2937");
                style.put("patientColumns", 2);
            }
            case "diagnostic_blue" -> {
                style.put("fontFamily", "Helvetica");
                style.put("fontSize", 9.5);
                style.put("accentColor", "#1D4ED8");
                style.put("tableHeaderColor", "#1E40AF");
                style.put("patientColumns", 2);
            }
            default -> {
                style.put("themeKey", "modern_teal");
                style.put("fontFamily", "Helvetica");
                style.put("fontSize", 9.5);
                style.put("accentColor", "#167B75");
                style.put("tableHeaderColor", "#0F766E");
                style.put("patientColumns", 2);
            }
        }

        Map<String, Object> root = new LinkedHashMap<>();
        root.put("pageSize", "A4");
        root.put("style", style);
        return root;
    }

    private boolean nameExists(UUID tenantId, String name) {
        Integer count = jdbc.queryForObject(
            "SELECT COUNT(*) FROM report_templates WHERE tenant_id = ? AND name = ?",
            Integer.class, tenantId, name
        );
        return count != null && count > 0;
    }

    private String resolveThemeKey(String explicitKey, Map<String, Object> config) {
        if (explicitKey != null && !explicitKey.isBlank()) {
            return explicitKey.trim().toLowerCase(Locale.ROOT);
        }
        Object styleObj = config.get("style");
        if (styleObj instanceof Map<?, ?> styleMap) {
            Object nested = styleMap.get("themeKey");
            if (nested != null && !String.valueOf(nested).isBlank()) {
                return String.valueOf(nested).trim().toLowerCase(Locale.ROOT);
            }
        }
        return "modern_teal";
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> sanitizeConfig(Map<String, Object> input) {
        if (input == null) return new LinkedHashMap<>();
        Map<String, Object> clean = new LinkedHashMap<>();
        for (var entry : input.entrySet()) {
            String key = entry.getKey();
            Object val = entry.getValue();
            if (val instanceof String str) {
                clean.put(key, sanitizeText(str, key));
            } else if (val instanceof Map<?, ?> nested) {
                clean.put(key, sanitizeConfig((Map<String, Object>) nested));
            } else {
                clean.put(key, val);
            }
        }
        return clean;
    }

    private String sanitizeText(String value, String fieldName) {
        if (value == null) return null;
        String trimmed = value.trim();
        String lower = trimmed.toLowerCase(Locale.ROOT);
        if (lower.contains("<script") || lower.contains("javascript:")
            || lower.contains("onerror=") || lower.contains("onload=")
            || HTML_TAG_PATTERN.matcher(trimmed).find()) {
            throw new IllegalArgumentException("Unsafe HTML content is not permitted in " + fieldName);
        }
        return trimmed;
    }

    private String json(Map<String, Object> configuration) throws Exception {
        return objectMapper.writeValueAsString(configuration == null ? Map.of() : configuration);
    }
}