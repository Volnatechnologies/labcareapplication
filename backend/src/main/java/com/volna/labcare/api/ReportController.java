package com.volna.labcare.api;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.lowagie.text.Document;
import com.lowagie.text.Element;
import com.lowagie.text.Font;
import com.lowagie.text.FontFactory;
import com.lowagie.text.Image;
import com.lowagie.text.Paragraph;
import com.lowagie.text.Phrase;
import com.lowagie.text.Rectangle;
import com.lowagie.text.pdf.PdfPCell;
import com.lowagie.text.pdf.PdfPTable;
import com.lowagie.text.pdf.PdfWriter;
import com.volna.labcare.security.LabCarePrincipal;
import java.io.ByteArrayOutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.time.LocalDate;
import java.time.Period;
import java.time.format.DateTimeFormatter;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/reports")
public class ReportController {

    private final JdbcTemplate jdbc;
    private final ObjectMapper objectMapper = new ObjectMapper();
    private final Path storageRoot;

    public ReportController(
        JdbcTemplate jdbc,
        @Value("${labcare.storage.directory:./data}") String storageDirectory
    ) {
        this.jdbc = jdbc;
        this.storageRoot = Path.of(storageDirectory).toAbsolutePath().normalize();
    }

    @GetMapping
    public List<Map<String, Object>> list(@AuthenticationPrincipal LabCarePrincipal principal) {
        return jdbc.queryForList(
            """
            SELECT o.id AS order_id, o.order_number, o.status AS order_status, o.created_at,
                   p.full_name AS patient_name, p.patient_number,
                   mr.id AS report_id, COALESCE(mr.status, 'PENDING') AS report_status,
                   mr.authorized_at, mr.verification_code,
                   (mr.pdf_data IS NOT NULL) AS pdf_generated,
                   (SELECT COUNT(*) FROM order_items oi WHERE oi.order_id = o.id) AS total_tests,
                   (SELECT COUNT(*) FROM order_items oi
                    JOIN test_results tr ON tr.order_item_id = oi.id AND tr.tenant_id = o.tenant_id
                    WHERE oi.order_id = o.id AND tr.status = 'AUTHORIZED') AS authorized_tests
            FROM test_orders o
            JOIN patients p ON p.id = o.patient_id
            LEFT JOIN medical_reports mr ON mr.order_id = o.id AND mr.tenant_id = o.tenant_id
            WHERE o.tenant_id = ?
            ORDER BY o.created_at DESC
            LIMIT 200
            """,
            principal.tenantId()
        );
    }

    @GetMapping("/{orderId}/summary")
    public Map<String, Object> summary(
        @AuthenticationPrincipal LabCarePrincipal principal,
        @PathVariable UUID orderId
    ) {
        Map<String, Object> order = loadOrderMetadata(principal.tenantId(), orderId);
        Map<String, Object> report = jdbc.query(
            """
            SELECT id, status, authorized_at, verification_code, (pdf_data IS NOT NULL) AS pdf_generated
            FROM medical_reports
            WHERE tenant_id = ? AND order_id = ?
            """,
            rs -> rs.next()
                ? Map.of(
                    "id", rs.getObject("id").toString(),
                    "status", rs.getString("status"),
                    "authorized_at", rs.getObject("authorized_at") == null ? "" : String.valueOf(rs.getObject("authorized_at")),
                    "verification_code", rs.getString("verification_code") == null ? "" : rs.getString("verification_code"),
                    "pdf_generated", rs.getBoolean("pdf_generated")
                )
                : Map.of("status", "PENDING", "pdf_generated", false),
            principal.tenantId(), orderId
        );
        List<Map<String, Object>> parameters = loadOrderParameters(principal.tenantId(), orderId);
        List<Map<String, Object>> remarks = loadClinicalRemarks(principal.tenantId(), orderId);
        return Map.of(
            "order", order,
            "report", report,
            "parameters", parameters,
            "remarks", remarks
        );
    }

    @PostMapping("/{orderId}/generate")
    @Transactional
    public ResponseEntity<byte[]> generate(
        @AuthenticationPrincipal LabCarePrincipal principal,
        @PathVariable UUID orderId,
        @RequestParam(defaultValue = "false") boolean inline
    ) throws Exception {
        Map<String, Object> order = loadOrderMetadata(principal.tenantId(), orderId);

        Map<String, Object> report = jdbc.queryForMap(
            "SELECT id, status, pdf_data, authorized_at FROM medical_reports WHERE tenant_id = ? AND order_id = ?",
            principal.tenantId(), orderId
        );
        if (!"AUTHORIZED".equals(report.get("status"))) {
            throw new IllegalStateException("Only an explicitly authorized report can be generated");
        }
        String disposition = inline ? "inline" : "attachment";
        UUID reportId = (UUID) report.get("id");
        byte[] existingPdf = (byte[]) report.get("pdf_data");
        if (existingPdf != null) {
            return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, disposition + "; filename=\"report-" + order.get("order_number") + ".pdf\"")
                .contentType(MediaType.APPLICATION_PDF)
                .body(existingPdf);
        }
        Integer incompleteItems = jdbc.queryForObject(
            """
            SELECT COUNT(*) FROM order_items oi
            WHERE oi.order_id = ?
              AND NOT EXISTS (
                  SELECT 1 FROM test_results tr
                  WHERE tr.order_item_id = oi.id AND tr.tenant_id = ?
                    AND tr.status = 'AUTHORIZED'
              )
            """,
            Integer.class, orderId, principal.tenantId()
        );
        if (incompleteItems == null || incompleteItems > 0) {
            throw new IllegalStateException("Every test result must be authorized before generating the report");
        }

        Map<String, Object> template = jdbc.query(
            """
            SELECT id, name, version_number, template_json
            FROM report_templates
            WHERE tenant_id = ? AND active = true AND is_default = true
            ORDER BY updated_at DESC
            LIMIT 1
            """,
            rs -> rs.next()
                ? Map.of("id", rs.getObject("id"), "name", rs.getString("name"),
                    "version_number", rs.getInt("version_number"), "template_json", rs.getString("template_json"))
                : Map.of(),
            principal.tenantId()
        );
        JsonNode templateConfig = template.isEmpty()
            ? objectMapper.createObjectNode()
            : objectMapper.readTree(String.valueOf(template.get("template_json")));
        JsonNode style = templateConfig.path("style");
        java.awt.Color accentColor = parseColor(style.path("accentColor").asText("#167B75"), new java.awt.Color(22, 123, 117));
        java.awt.Color tableHeaderColor = parseColor(style.path("tableHeaderColor").asText("#304A5E"), new java.awt.Color(48, 74, 94));
        float baseFontSize = bounded(style.path("fontSize").asDouble(9), 7, 14);
        float marginTop = mmToPoints(bounded(style.path("marginTopMm").asDouble(12.7), 5, 32));
        float marginRight = mmToPoints(bounded(style.path("marginRightMm").asDouble(12.7), 5, 32));
        float marginBottom = mmToPoints(bounded(style.path("marginBottomMm").asDouble(12.7), 5, 32));
        float marginLeft = mmToPoints(bounded(style.path("marginLeftMm").asDouble(12.7), 5, 32));
        int patientColumns = style.path("patientColumns").asInt(4) == 2 ? 2 : 4;
        String fontFamily = switch (style.path("fontFamily").asText("Helvetica")) {
            case "Times" -> FontFactory.TIMES;
            case "Courier" -> FontFactory.COURIER;
            default -> FontFactory.HELVETICA;
        };
        String boldFontFamily = switch (fontFamily) {
            case FontFactory.TIMES -> FontFactory.TIMES_BOLD;
            case FontFactory.COURIER -> FontFactory.COURIER_BOLD;
            default -> FontFactory.HELVETICA_BOLD;
        };

        ByteArrayOutputStream output = new ByteArrayOutputStream();
        Document document = new Document(com.lowagie.text.PageSize.A4, marginLeft, marginRight, marginTop, marginBottom);
        PdfWriter.getInstance(document, output);
        document.open();

        Font labFont = FontFactory.getFont(boldFontFamily, baseFontSize + 7, java.awt.Color.DARK_GRAY);
        Font metaFont = FontFactory.getFont(fontFamily, Math.max(7f, baseFontSize - 1), java.awt.Color.DARK_GRAY);
        Font titleFont = FontFactory.getFont(boldFontFamily, baseFontSize + 2, java.awt.Color.WHITE);
        Font labelFont = FontFactory.getFont(boldFontFamily, Math.max(7f, baseFontSize - 1), java.awt.Color.DARK_GRAY);
        Font valueFont = FontFactory.getFont(fontFamily, baseFontSize, java.awt.Color.BLACK);
        Font boldValueFont = FontFactory.getFont(boldFontFamily, baseFontSize, java.awt.Color.BLACK);
        Font tableHeaderFont = FontFactory.getFont(boldFontFamily, Math.max(7.5f, baseFontSize - 0.5f), java.awt.Color.WHITE);
        Font highFlagFont = FontFactory.getFont(boldFontFamily, baseFontSize, new java.awt.Color(180, 35, 24));
        Font lowFlagFont = FontFactory.getFont(boldFontFamily, baseFontSize, new java.awt.Color(18, 92, 168));
        Font normalFlagFont = FontFactory.getFont(fontFamily, baseFontSize, new java.awt.Color(24, 121, 78));

        String laboratoryName = value(order, "laboratory_name", "Laboratory");
        String reportHeader = templateConfig.path("style").path("headerText").asText(
            value(order, "report_header", "")
        );
        String storedLogo = value(order, "report_logo_url", "");
        if (!storedLogo.isBlank()) {
            String expectedPrefix = "tenants/" + principal.tenantId() + "/";
            if (!storedLogo.startsWith(expectedPrefix)) {
                throw new IllegalStateException("Configured laboratory logo path is invalid");
            }
            Path logoPath = storageRoot.resolve(storedLogo).normalize();
            if (!logoPath.startsWith(storageRoot) || !Files.isRegularFile(logoPath)) {
                throw new IllegalStateException("Configured laboratory logo file is unavailable");
            }
            Image logo = Image.getInstance(Files.readAllBytes(logoPath));
            logo.scaleToFit(120, 55);
            logo.setAlignment(Element.ALIGN_CENTER);
            document.add(logo);
        }
        Paragraph header = new Paragraph(reportHeader.isBlank() ? laboratoryName : reportHeader, labFont);
        header.setAlignment(Element.ALIGN_CENTER);
        document.add(header);

        String laboratoryAddress = value(order, "laboratory_address", value(order, "branch_address", ""));
        String laboratoryPhone = value(order, "laboratory_phone", value(order, "branch_phone", ""));
        String laboratoryEmail = value(order, "laboratory_email", value(order, "branch_email", ""));
        String registration = value(order, "registration_number", "");
        String gstin = value(order, "gstin", "");
        Paragraph labMeta = new Paragraph(
            laboratoryAddress
                + (laboratoryPhone.isBlank() ? "" : " | Phone: " + laboratoryPhone)
                + (laboratoryEmail.isBlank() ? "" : " | Email: " + laboratoryEmail)
                + (registration.isBlank() ? "" : " | Reg. No.: " + registration)
                + (gstin.isBlank() ? "" : " | GSTIN: " + gstin),
            metaFont
        );
        labMeta.setAlignment(Element.ALIGN_CENTER);
        labMeta.setSpacingAfter(8);
        document.add(labMeta);

        String reportTitle = style.path("reportTitle").asText("DIAGNOSTIC REPORT");
        Paragraph title = new Paragraph(reportTitle, titleFont);
        title.setAlignment(Element.ALIGN_CENTER);
        PdfPTable titleBar = new PdfPTable(1);
        titleBar.setWidthPercentage(100);
        PdfPCell titleCell = new PdfPCell(title);
        titleCell.setBackgroundColor(accentColor);
        titleCell.setBorder(Rectangle.NO_BORDER);
        titleCell.setPadding(6);
        titleBar.addCell(titleCell);
        document.add(titleBar);

        PdfPTable patientTable = new PdfPTable(patientColumns);
        patientTable.setWidthPercentage(100);
        patientTable.setSpacingBefore(8);
        patientTable.setSpacingAfter(10);
        addInfoCell(patientTable, "Patient", value(order, "patient_name", "-"), labelFont, boldValueFont);
        addInfoCell(patientTable, "Patient ID", value(order, "patient_number", "-"), labelFont, valueFont);
        addInfoCell(patientTable, "Sex / Age", value(order, "sex", "-") + " / " + calculateAge(order.get("date_of_birth")), labelFont, valueFont);
        addInfoCell(patientTable, "Phone", value(order, "patient_phone", "-"), labelFont, valueFont);
        addInfoCell(patientTable, "Referring doctor", value(order, "doctor_name", "-")
            + (value(order, "doctor_registration", "").isBlank() ? "" : " (" + value(order, "doctor_registration", "") + ")"),
            labelFont, valueFont);
        addInfoCell(patientTable, "Order no.", value(order, "order_number", "-"), labelFont, boldValueFont);
        addInfoCell(patientTable, "Sample / Specimen",
            value(order, "sample_barcode", "-")
                + (value(order, "specimen_type", "").isBlank() ? "" : " (" + value(order, "specimen_type", "") + ")"),
            labelFont, valueFont);
        addInfoCell(patientTable, "Collected / Received",
            formatTimestamp(order.get("collected_at")) + " / " + formatTimestamp(order.get("received_at")),
            labelFont, valueFont);
        document.add(patientTable);

        List<Map<String, Object>> parameters = loadOrderParameters(principal.tenantId(), orderId);
        PdfPTable table = new PdfPTable(6);
        table.setWidthPercentage(100);
        table.setWidths(new float[]{3.0f, 1.3f, 1.0f, 2.0f, 1.1f, 2.1f});
        table.setHeaderRows(1);

        java.awt.Color borderColor = new java.awt.Color(218, 224, 232);
        java.awt.Color stripeColor = new java.awt.Color(247, 250, 252);

        for (String heading : List.of("Test / Parameter", "Result", "Unit", "Reference range", "Flag", "Remark")) {
            PdfPCell cell = new PdfPCell(new Phrase(heading, tableHeaderFont));
            cell.setBackgroundColor(tableHeaderColor);
            cell.setBorderColor(tableHeaderColor);
            cell.setPadding(6);
            table.addCell(cell);
        }

        int rowIndex = 0;
        for (Map<String, Object> parameter : parameters) {
            java.awt.Color rowBg = (rowIndex++ % 2 == 1) ? stripeColor : java.awt.Color.WHITE;

            PdfPCell testCell = new PdfPCell();
            testCell.setBackgroundColor(rowBg);
            testCell.setBorderColor(borderColor);
            testCell.setPadding(5);
            testCell.addElement(new Paragraph(value(parameter, "test_name", ""), labelFont));
            testCell.addElement(new Paragraph(value(parameter, "parameter_name", "-"), valueFont));
            table.addCell(testCell);

            String resultText = parameter.get("numeric_value") != null
                ? String.valueOf(parameter.get("numeric_value"))
                : (parameter.get("textual_value") == null ? "-" : String.valueOf(parameter.get("textual_value")));
            String flagText = parameter.get("flag") == null ? "-" : String.valueOf(parameter.get("flag")).trim().toUpperCase();
            boolean abnormal = List.of("HIGH", "LOW", "ABNORMAL", "CRITICAL").contains(flagText);
            Font resultFont = abnormal ? ("LOW".equals(flagText) ? lowFlagFont : highFlagFont) : boldValueFont;
            Font flagFont = switch (flagText) {
                case "HIGH", "ABNORMAL", "CRITICAL" -> highFlagFont;
                case "LOW" -> lowFlagFont;
                case "NORMAL" -> normalFlagFont;
                default -> valueFont;
            };

            table.addCell(styledCell(resultText, resultFont, rowBg, borderColor, Element.ALIGN_LEFT));
            table.addCell(styledCell(value(parameter, "unit", "-"), valueFont, rowBg, borderColor, Element.ALIGN_LEFT));
            table.addCell(styledCell(referenceRange(parameter), valueFont, rowBg, borderColor, Element.ALIGN_LEFT));
            table.addCell(styledCell(flagText, flagFont, rowBg, borderColor, Element.ALIGN_CENTER));
            table.addCell(styledCell(value(parameter, "remark", "-"), valueFont, rowBg, borderColor, Element.ALIGN_LEFT));
        }
        document.add(table);

        List<Map<String, Object>> remarks = loadClinicalRemarks(principal.tenantId(), orderId);
        if (!remarks.isEmpty()) {
            PdfPTable remarksBox = new PdfPTable(1);
            remarksBox.setWidthPercentage(100);
            remarksBox.setSpacingBefore(10);
            PdfPCell remarksCell = new PdfPCell();
            remarksCell.setBackgroundColor(stripeColor);
            remarksCell.setBorderColor(borderColor);
            remarksCell.setPadding(7);
            remarksCell.addElement(new Paragraph("Clinical remarks", labelFont));
            for (Map<String, Object> item : remarks) {
                remarksCell.addElement(new Paragraph(
                    value(item, "test_name", "Observation") + ": " + value(item, "professional_comment", ""),
                    valueFont
                ));
            }
            remarksBox.addCell(remarksCell);
            document.add(remarksBox);
        }

        Paragraph endMarker = new Paragraph("*** End of Report ***", metaFont);
        endMarker.setAlignment(Element.ALIGN_CENTER);
        endMarker.setSpacingBefore(14);
        document.add(endMarker);

        String signatory = value(order, "report_signatory", "");
        String footer = templateConfig.path("style").path("footerText").asText(
            value(order, "report_footer", "")
        );
        Paragraph signature = new Paragraph(
            (signatory.isBlank() ? "Authorized laboratory professional" : signatory)
                + "\nAuthorized on: " + formatTimestamp(report.get("authorized_at")),
            labelFont
        );
        signature.setAlignment(switch (style.path("signatureAlignment").asText("RIGHT")) {
            case "LEFT" -> Element.ALIGN_LEFT;
            case "CENTER" -> Element.ALIGN_CENTER;
            default -> Element.ALIGN_RIGHT;
        });
        signature.setSpacingBefore(18);
        document.add(signature);

        Paragraph reportMetaFooter = new Paragraph(
            "Report ID: " + reportId + " | Order: " + value(order, "order_number", "-")
                + " | Branch: " + value(order, "branch_name", "-"),
            metaFont
        );
        reportMetaFooter.setAlignment(Element.ALIGN_CENTER);
        reportMetaFooter.setSpacingBefore(12);
        document.add(reportMetaFooter);

        if (!footer.isBlank()) {
            Paragraph reportFooter = new Paragraph(footer, metaFont);
            reportFooter.setAlignment(Element.ALIGN_CENTER);
            reportFooter.setSpacingBefore(6);
            document.add(reportFooter);
        }
        document.close();

        byte[] pdf = output.toByteArray();
        String verificationCode;
        try {
            verificationCode = HexFormat.of().formatHex(
                MessageDigest.getInstance("SHA-256").digest(pdf)
            ).substring(0, 32).toUpperCase();
        } catch (Exception exception) {
            throw new IllegalStateException("Unable to create report verification code", exception);
        }
        jdbc.update(
            "UPDATE medical_reports SET pdf_object_key = ?, pdf_data = ?, verification_code = ?, updated_at = CURRENT_TIMESTAMP WHERE id = ? AND tenant_id = ? AND status = 'AUTHORIZED' AND pdf_data IS NULL",
            "reports/" + reportId + "/v1.pdf", pdf, verificationCode, reportId,
            principal.tenantId()
        );
        Integer nextVersion = jdbc.queryForObject(
            "SELECT COALESCE(MAX(version_number), 0) + 1 FROM report_versions WHERE report_id = ?",
            Integer.class, reportId
        );
        jdbc.update(
            """
            INSERT INTO report_versions(
                tenant_id, report_id, version_number, pdf_object_key, snapshot, created_by
            ) VALUES (?, ?, ?, ?, CAST(? AS jsonb), ?)
            """,
            principal.tenantId(), reportId, nextVersion,
            "reports/" + reportId + "/v" + nextVersion + ".pdf",
            objectMapper.writeValueAsString(Map.of(
                "templateId", template.getOrDefault("id", ""),
                "templateName", template.getOrDefault("name", "Default"),
                "templateVersion", template.getOrDefault("version_number", 0),
                "templateConfiguration", templateConfig
            )),
            principal.userId()
        );

        return ResponseEntity.ok()
            .header(HttpHeaders.CONTENT_DISPOSITION, disposition + "; filename=\"report-" + order.get("order_number") + ".pdf\"")
            .contentType(MediaType.APPLICATION_PDF)
            .body(pdf);
    }

    private Map<String, Object> loadOrderMetadata(UUID tenantId, UUID orderId) {
        return jdbc.queryForMap(
            """
            SELECT o.id AS order_id, o.order_number, o.status, o.created_at,
                   p.full_name AS patient_name, p.patient_number, p.date_of_birth,
                   p.sex, p.phone AS patient_phone, p.address AS patient_address,
                   b.name AS branch_name, b.address AS branch_address,
                   b.phone AS branch_phone, b.email AS branch_email,
                   d.name AS doctor_name, d.registration_number AS doctor_registration,
                   t.name AS laboratory_name, t.address AS laboratory_address,
                   t.phone AS laboratory_phone, t.email AS laboratory_email,
                   t.registration_number AS registration_number, t.gstin,
                   s.report_header, s.report_footer, s.report_signatory, s.report_logo_url,
                   sm.barcode AS sample_barcode, sm.specimen_type, sm.collected_at, sm.received_at
            FROM test_orders o
            JOIN patients p ON p.id = o.patient_id
            JOIN branches b ON b.id = o.branch_id
            LEFT JOIN doctors d ON d.id = o.doctor_id
            JOIN tenants t ON t.id = o.tenant_id
            LEFT JOIN tenant_settings s ON s.tenant_id = o.tenant_id
            LEFT JOIN LATERAL (
                SELECT sample.barcode, sample.specimen_type, sample.collected_at, sample.received_at
                FROM samples sample
                WHERE sample.order_id = o.id AND sample.tenant_id = o.tenant_id
                ORDER BY sample.created_at DESC
                LIMIT 1
            ) sm ON true
            WHERE o.id = ? AND o.tenant_id = ?
            """,
            orderId, tenantId
        );
    }

    private List<Map<String, Object>> loadOrderParameters(UUID tenantId, UUID orderId) {
        return jdbc.queryForList(
            """
            SELECT t.name AS test_name, tp.name AS parameter_name, tp.unit,
                   rp.numeric_value, rp.textual_value, rp.flag, rp.remark,
                   tr.status AS result_status,
                   rr.textual_range, rr.low_value, rr.high_value
            FROM order_items oi
            JOIN tests t ON t.id = oi.test_id
            JOIN test_parameters tp ON tp.test_id = oi.test_id
            JOIN test_orders o ON o.id = oi.order_id
            JOIN patients p ON p.id = o.patient_id
            LEFT JOIN test_results tr ON tr.order_item_id = oi.id AND tr.tenant_id = o.tenant_id
            LEFT JOIN result_parameters rp ON rp.result_id = tr.id AND rp.parameter_id = tp.id
            LEFT JOIN LATERAL (
                SELECT r.low_value, r.high_value, r.textual_range
                FROM reference_ranges r
                WHERE r.parameter_id = tp.id
                  AND (r.sex IS NULL OR r.sex = p.sex)
                  AND (r.age_min_months IS NULL OR r.age_min_months <=
                      (EXTRACT(YEAR FROM age(CURRENT_DATE, p.date_of_birth)) * 12
                       + EXTRACT(MONTH FROM age(CURRENT_DATE, p.date_of_birth))))
                  AND (r.age_max_months IS NULL OR r.age_max_months >=
                      (EXTRACT(YEAR FROM age(CURRENT_DATE, p.date_of_birth)) * 12
                       + EXTRACT(MONTH FROM age(CURRENT_DATE, p.date_of_birth))))
                ORDER BY (r.sex IS NOT NULL) DESC, (r.age_min_months IS NOT NULL) DESC
                LIMIT 1
            ) rr ON true
            WHERE o.id = ? AND o.tenant_id = ?
            ORDER BY t.name, tp.sort_order
            """,
            orderId, tenantId
        );
    }

    private List<Map<String, Object>> loadClinicalRemarks(UUID tenantId, UUID orderId) {
        return jdbc.queryForList(
            """
            SELECT DISTINCT t.name AS test_name, tr.professional_comment
            FROM test_results tr
            JOIN order_items oi ON oi.id = tr.order_item_id
            JOIN tests t ON t.id = oi.test_id
            WHERE oi.order_id = ? AND tr.tenant_id = ?
              AND tr.professional_comment IS NOT NULL
              AND BTRIM(tr.professional_comment) <> ''
            ORDER BY t.name
            """,
            orderId, tenantId
        );
    }

    private static PdfPCell styledCell(String text, Font font, java.awt.Color bg,
                                       java.awt.Color borderColor, int alignment) {
        PdfPCell cell = new PdfPCell(new Phrase(text, font));
        cell.setBackgroundColor(bg);
        cell.setBorderColor(borderColor);
        cell.setPadding(5);
        cell.setHorizontalAlignment(alignment);
        cell.setVerticalAlignment(Element.ALIGN_MIDDLE);
        return cell;
    }

    private static String value(Map<String, Object> map, String key, String fallback) {
        Object value = map.get(key);
        if (value == null) return fallback;
        String text = String.valueOf(value).trim();
        return text.isEmpty() ? fallback : text;
    }

    private static void addInfoCell(PdfPTable table, String label, String value,
                                    Font labelFont, Font valueFont) {
        PdfPCell cell = new PdfPCell();
        cell.setBorder(Rectangle.BOTTOM);
        cell.setBorderColor(java.awt.Color.LIGHT_GRAY);
        cell.setPadding(5);
        cell.addElement(new Paragraph(label, labelFont));
        cell.addElement(new Paragraph(value, valueFont));
        table.addCell(cell);
    }

    private static String calculateAge(Object dateOfBirth) {
        if (dateOfBirth == null) return "-";
        try {
            LocalDate birthDate = dateOfBirth instanceof java.sql.Date sqlDate
                ? sqlDate.toLocalDate()
                : LocalDate.parse(String.valueOf(dateOfBirth).substring(0, 10));
            Period period = Period.between(birthDate, LocalDate.now());
            if (period.getYears() > 0) return period.getYears() + " years";
            if (period.getMonths() > 0) return period.getMonths() + " months";
            return period.getDays() + " days";
        } catch (Exception exception) {
            return "-";
        }
    }

    private static String formatTimestamp(Object timestamp) {
        if (timestamp == null) return "-";
        try {
            if (timestamp instanceof java.sql.Timestamp sqlTimestamp) {
                return sqlTimestamp.toLocalDateTime().format(DateTimeFormatter.ofPattern("dd MMM yyyy, HH:mm"));
            }
            String text = String.valueOf(timestamp).replace('T', ' ');
            return text.length() >= 16 ? text.substring(0, 16) : text;
        } catch (Exception exception) {
            return String.valueOf(timestamp);
        }
    }

    private static String referenceRange(Map<String, Object> parameter) {
        Object textual = parameter.get("textual_range");
        if (textual != null && !String.valueOf(textual).isBlank()) return String.valueOf(textual);
        Object low = parameter.get("low_value");
        Object high = parameter.get("high_value");
        if (low != null && high != null) return low + " - " + high;
        if (low != null) return ">= " + low;
        if (high != null) return "<= " + high;
        return "-";
    }

    private static float bounded(double value, double minimum, double maximum) {
        return (float) Math.max(minimum, Math.min(maximum, value));
    }

    private static float mmToPoints(float millimeters) {
        return millimeters * 72f / 25.4f;
    }

    private static java.awt.Color parseColor(String value, java.awt.Color fallback) {
        try {
            if (!value.matches("#[0-9a-fA-F]{6}")) return fallback;
            return java.awt.Color.decode(value);
        } catch (NumberFormatException exception) {
            return fallback;
        }
    }

    @GetMapping("/{reportId}/access-log")
    @Transactional
    public ResponseEntity<Map<String, Object>> logAccess(
        @AuthenticationPrincipal LabCarePrincipal principal,
        @PathVariable UUID reportId
    ) {
        Integer count = jdbc.queryForObject(
            "SELECT COUNT(*) FROM medical_reports WHERE id = ? AND tenant_id = ?",
            Integer.class, reportId, principal.tenantId()
        );
        if (count == null || count == 0) {
            throw new jakarta.persistence.EntityNotFoundException("Report not found");
        }
        jdbc.update(
            "INSERT INTO report_access_logs(tenant_id, report_id, user_id, action) VALUES (?, ?, ?, 'VIEW')",
            principal.tenantId(), reportId, principal.userId()
        );
        jdbc.update(
            "INSERT INTO report_access_logs(tenant_id, report_id, user_id, action) VALUES (?, ?, ?, 'DOWNLOAD')",
            principal.tenantId(), reportId, principal.userId()
        );
        return ResponseEntity.ok(Map.of("logged", true));
    }

    @GetMapping("/{reportId}/download")
    @Transactional
    public ResponseEntity<byte[]> download(
        @AuthenticationPrincipal LabCarePrincipal principal,
        @PathVariable UUID reportId,
        @RequestParam(defaultValue = "false") boolean inline
    ) {
        Map<String, Object> report = jdbc.queryForMap(
            """
            SELECT mr.pdf_data, mr.status, mr.verification_code,
                   o.order_number
            FROM medical_reports mr
            JOIN test_orders o ON o.id = mr.order_id
            WHERE mr.id = ? AND mr.tenant_id = ? AND mr.status = 'AUTHORIZED'
            """,
            reportId, principal.tenantId()
        );
        byte[] pdf = (byte[]) report.get("pdf_data");
        if (pdf == null) {
            throw new jakarta.persistence.EntityNotFoundException("Authorized PDF not found");
        }
        jdbc.update(
            "INSERT INTO report_access_logs(tenant_id, report_id, user_id, action) VALUES (?, ?, ?, ?)",
            principal.tenantId(), reportId, principal.userId(), inline ? "VIEW" : "DOWNLOAD"
        );
        String disposition = inline ? "inline" : "attachment";
        return ResponseEntity.ok()
            .header(HttpHeaders.CONTENT_DISPOSITION,
                disposition + "; filename=\"report-" + report.get("order_number") + ".pdf\"")
            .contentType(MediaType.APPLICATION_PDF)
            .body(pdf);
    }
}