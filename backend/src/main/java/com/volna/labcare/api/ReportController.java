package com.volna.labcare.api;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.lowagie.text.Document;
import com.lowagie.text.Element;
import com.lowagie.text.Font;
import com.lowagie.text.FontFactory;
import com.lowagie.text.Image;
import com.lowagie.text.PageSize;
import com.lowagie.text.Paragraph;
import com.lowagie.text.Phrase;
import com.lowagie.text.Rectangle;
import com.lowagie.text.pdf.BaseFont;
import com.lowagie.text.pdf.ColumnText;
import com.lowagie.text.pdf.PdfContentByte;
import com.lowagie.text.pdf.PdfPCell;
import com.lowagie.text.pdf.PdfPTable;
import com.lowagie.text.pdf.PdfPageEventHelper;
import com.lowagie.text.pdf.PdfTemplate;
import com.lowagie.text.pdf.PdfWriter;
import com.volna.labcare.security.LabCarePrincipal;
import jakarta.persistence.EntityNotFoundException;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.time.LocalDate;
import java.time.Period;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import javax.imageio.ImageIO;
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

    private record ParamRow(
        String testName,
        String parameterName,
        String unit,
        String resultText,
        String referenceRange,
        String flag,
        String remark
    ) {}

    private record ResolvedTemplate(
        UUID id,
        String name,
        int versionNumber,
        String themeKey,
        JsonNode config
    ) {}

    private static final class PageFooterEvent extends PdfPageEventHelper {
        private final String footerNotice;
        private PdfTemplate totalPages;
        private BaseFont baseFont;

        PageFooterEvent(String footerNotice) {
            this.footerNotice = footerNotice;
        }

        @Override
        public void onOpenDocument(PdfWriter writer, Document document) {
            totalPages = writer.getDirectContent().createTemplate(30, 14);
            try {
                baseFont = BaseFont.createFont(BaseFont.HELVETICA, BaseFont.CP1252, BaseFont.NOT_EMBEDDED);
            } catch (Exception ex) {
                throw new IllegalStateException(ex);
            }
        }

        @Override
        public void onEndPage(PdfWriter writer, Document document) {
            PdfContentByte cb = writer.getDirectContent();
            float y = document.bottom() - 14;
            cb.saveState();
            cb.setColorStroke(new Color(203, 213, 225));
            cb.setLineWidth(0.6f);
            cb.moveTo(document.left(), y + 9);
            cb.lineTo(document.right(), y + 9);
            cb.stroke();
            cb.restoreState();

            Font footerFont = new Font(baseFont, 7.5f, Font.NORMAL, new Color(71, 85, 105));
            String leftText = (footerNotice == null || footerNotice.isBlank())
                ? "This is a computer generated report and does not require a physical signature."
                : footerNotice;
            ColumnText.showTextAligned(
                cb, Element.ALIGN_LEFT, new Phrase(leftText, footerFont),
                document.left(), y - 2, 0
            );

            String pageText = "Page " + writer.getPageNumber() + " of ";
            float textWidth = baseFont.getWidthPoint(pageText, 7.5f);
            float rightX = document.right() - 18;
            cb.beginText();
            cb.setFontAndSize(baseFont, 7.5f);
            cb.setColorFill(new Color(71, 85, 105));
            cb.setTextMatrix(rightX - textWidth, y - 2);
            cb.showText(pageText);
            cb.endText();
            cb.addTemplate(totalPages, rightX, y - 2);
        }

        @Override
        public void onCloseDocument(PdfWriter writer, Document document) {
            totalPages.beginText();
            totalPages.setFontAndSize(baseFont, 7.5f);
            totalPages.setColorFill(new Color(71, 85, 105));
            totalPages.setTextMatrix(0, 0);
            totalPages.showText(String.valueOf(writer.getPageNumber() - 1));
            totalPages.endText();
        }
    }

    @GetMapping
    public List<?> list(@AuthenticationPrincipal LabCarePrincipal principal) {
        return jdbc.queryForList(
            """
            SELECT o.id AS order_id, o.order_number, o.status AS order_status, o.created_at,
                   p.full_name AS patient_name, p.patient_number,
                   mr.id AS report_id, COALESCE(mr.status, 'PENDING') AS report_status,
                   mr.authorized_at, mr.verification_code, mr.template_version,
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
    ) throws Exception {
        var order = loadOrderMetadata(principal.tenantId(), orderId);
        var reportRows = jdbc.queryForList(
            """
            SELECT id, status, authorized_at, verification_code,
                   template_id, template_version, template_snapshot::text AS template_snapshot,
                   (pdf_data IS NOT NULL) AS pdf_generated
            FROM medical_reports
            WHERE tenant_id = ? AND order_id = ?
            """,
            principal.tenantId(), orderId
        );
        Map<String, Object> report = new LinkedHashMap<>();
        if (reportRows.isEmpty()) {
            report.put("status", "PENDING");
            report.put("pdf_generated", false);
        } else {
            var row = reportRows.get(0);
            report.put("id", row.get("id").toString());
            report.put("status", row.get("status"));
            report.put("authorized_at", row.get("authorized_at") == null ? "" : String.valueOf(row.get("authorized_at")));
            report.put("verification_code", row.get("verification_code") == null ? "" : String.valueOf(row.get("verification_code")));
            report.put("template_version", row.get("template_version"));
            report.put("pdf_generated", Boolean.TRUE.equals(row.get("pdf_generated")));
        }

        var parameters = loadOrderParametersRaw(principal.tenantId(), orderId);
        var remarks = loadClinicalRemarks(principal.tenantId(), orderId);
        ResolvedTemplate activeTemplate = resolveTemplate(principal.tenantId(), null, null);

        Map<String, Object> response = new LinkedHashMap<>();
        response.put("order", order);
        response.put("report", report);
        response.put("parameters", parameters);
        response.put("remarks", remarks);
        response.put("activeTemplate", Map.of(
            "id", activeTemplate.id() == null ? "" : activeTemplate.id().toString(),
            "name", activeTemplate.name(),
            "versionNumber", activeTemplate.versionNumber(),
            "themeKey", activeTemplate.themeKey(),
            "configuration", objectMapper.convertValue(activeTemplate.config(), Map.class)
        ));
        return response;
    }

    @GetMapping("/{orderId}/preview-pdf")
    public ResponseEntity<byte[]> previewPdf(
        @AuthenticationPrincipal LabCarePrincipal principal,
        @PathVariable UUID orderId,
        @RequestParam(required = false) UUID templateId,
        @RequestParam(required = false) String themeKey,
        @RequestParam(defaultValue = "true") boolean inline
    ) throws Exception {
        var order = loadOrderMetadata(principal.tenantId(), orderId);
        var reportRows = jdbc.queryForList(
            "SELECT id, status, authorized_at, verification_code FROM medical_reports WHERE tenant_id = ? AND order_id = ?",
            principal.tenantId(), orderId
        );
        boolean isAuthorized = !reportRows.isEmpty() && "AUTHORIZED".equals(reportRows.get(0).get("status"));
        Object reportId = reportRows.isEmpty() ? orderId : reportRows.get(0).get("id");
        Object authorizedAt = reportRows.isEmpty() ? null : reportRows.get(0).get("authorized_at");
        String existingCode = reportRows.isEmpty() || reportRows.get(0).get("verification_code") == null
            ? "PREVIEW-" + orderId.toString().substring(0, 8).toUpperCase()
            : String.valueOf(reportRows.get(0).get("verification_code"));

        ResolvedTemplate template = resolveTemplate(principal.tenantId(), templateId, themeKey);
        byte[] pdf = renderReportPdf(principal.tenantId(), orderId, order, reportId, authorizedAt, existingCode, isAuthorized, template);
        String disposition = inline ? "inline" : "attachment";
        return ResponseEntity.ok()
            .header(HttpHeaders.CONTENT_DISPOSITION, disposition + "; filename=\"preview-" + order.get("order_number") + ".pdf\"")
            .contentType(MediaType.APPLICATION_PDF)
            .body(pdf);
    }

    @PostMapping("/{orderId}/generate")
    @Transactional
    public ResponseEntity<byte[]> generate(
        @AuthenticationPrincipal LabCarePrincipal principal,
        @PathVariable UUID orderId,
        @RequestParam(defaultValue = "false") boolean inline,
        @RequestParam(defaultValue = "false") boolean refresh
    ) throws Exception {
        var order = loadOrderMetadata(principal.tenantId(), orderId);
        var report = jdbc.queryForMap(
            "SELECT id, status, pdf_data, authorized_at, verification_code FROM medical_reports WHERE tenant_id = ? AND order_id = ?",
            principal.tenantId(), orderId
        );
        if (!"AUTHORIZED".equals(report.get("status"))) {
            throw new IllegalStateException("Only an explicitly authorized report can be generated");
        }
        String disposition = inline ? "inline" : "attachment";
        UUID reportId = (UUID) report.get("id");
        byte[] existingPdf = (byte[]) report.get("pdf_data");
        if (existingPdf != null && !refresh) {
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

        ResolvedTemplate template = resolveTemplate(principal.tenantId(), null, null);
        String verificationSeed = reportId + "|" + order.get("order_number") + "|" + report.get("authorized_at");
        String verificationCode = sha256Hex(verificationSeed).substring(0, 24).toUpperCase();

        byte[] pdf = renderReportPdf(
            principal.tenantId(), orderId, order, reportId,
            report.get("authorized_at"), verificationCode, true, template
        );

        String finalCode = sha256Hex(pdf).substring(0, 32).toUpperCase();
        String snapshotJson = objectMapper.writeValueAsString(Map.of(
            "templateId", template.id() == null ? "" : template.id().toString(),
            "templateName", template.name(),
            "templateVersion", template.versionNumber(),
            "themeKey", template.themeKey(),
            "templateConfiguration", template.config()
        ));

        jdbc.update(
            """
            UPDATE medical_reports
            SET pdf_object_key = ?,
                pdf_data = ?,
                verification_code = ?,
                template_id = ?,
                template_version = ?,
                template_snapshot = CAST(? AS jsonb),
                updated_at = CURRENT_TIMESTAMP
            WHERE id = ? AND tenant_id = ? AND status = 'AUTHORIZED' AND (? = true OR pdf_data IS NULL)
            """,
            "reports/" + reportId + "/v1.pdf", pdf, finalCode,
            template.id(), template.versionNumber(), snapshotJson,
            reportId, principal.tenantId(), refresh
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
            snapshotJson, principal.userId()
        );

        return ResponseEntity.ok()
            .header(HttpHeaders.CONTENT_DISPOSITION, disposition + "; filename=\"report-" + order.get("order_number") + ".pdf\"")
            .contentType(MediaType.APPLICATION_PDF)
            .body(pdf);
    }

    private byte[] renderReportPdf(
        UUID tenantId,
        UUID orderId,
        Map<String, Object> order,
        Object reportId,
        Object authorizedAt,
        String verificationCode,
        boolean isAuthorized,
        ResolvedTemplate template
    ) throws Exception {
        JsonNode config = template.config();
        JsonNode style = config.path("style");
        String themeKey = style.path("themeKey").asText(template.themeKey()).toLowerCase(Locale.ROOT);
        boolean isMinimal = "minimal_monochrome".equals(themeKey);

        Color accentColor = parseColor(style.path("accentColor").asText("#167B75"), new Color(22, 123, 117));
        Color tableHeaderColor = parseColor(style.path("tableHeaderColor").asText("#0F766E"), new Color(15, 118, 110));
        Color softTint = isMinimal
            ? Color.WHITE
            : ("diagnostic_blue".equals(themeKey)
                ? new Color(239, 246, 255)
                : ("classic_clinical".equals(themeKey) ? new Color(241, 245, 249) : new Color(230, 244, 243)));

        float baseFontSize = bounded(style.path("fontSize").asDouble(9.5), 7, 14);
        float marginTop = mmToPoints(bounded(style.path("marginTopMm").asDouble(12.7), 5, 32));
        float marginRight = mmToPoints(bounded(style.path("marginRightMm").asDouble(12.7), 5, 32));
        float marginBottom = mmToPoints(bounded(style.path("marginBottomMm").asDouble(16.0), 10, 32));
        float marginLeft = mmToPoints(bounded(style.path("marginLeftMm").asDouble(12.7), 5, 32));
        int patientColumns = style.path("patientColumns").asInt(2) == 4 ? 4 : 2;
        boolean showRemarkColumn = style.path("showRemarkColumn").asBoolean(true);
        boolean showQrCode = style.path("showQrCode").asBoolean(true);
        boolean showInterpretation = style.path("showInterpretation").asBoolean(true);
        boolean showTechnicianSignatory = style.path("showTechnicianSignatory").asBoolean(true);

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
        String italicFontFamily = switch (fontFamily) {
            case FontFactory.TIMES -> FontFactory.TIMES_ITALIC;
            case FontFactory.COURIER -> FontFactory.COURIER_OBLIQUE;
            default -> FontFactory.HELVETICA_OBLIQUE;
        };

        String footerText = style.path("footerText").asText(value(order, "report_footer", ""));

        ByteArrayOutputStream output = new ByteArrayOutputStream();
        Document document = new Document(PageSize.A4, marginLeft, marginRight, marginTop, marginBottom);
        PdfWriter writer = PdfWriter.getInstance(document, output);
        writer.setPageEvent(new PageFooterEvent(footerText));
        document.open();

        Font labFont = FontFactory.getFont(boldFontFamily, baseFontSize + 6.5f, isMinimal ? Color.BLACK : accentColor);
        Font subFont = FontFactory.getFont(fontFamily, Math.max(7.5f, baseFontSize - 0.5f), new Color(51, 65, 85));
        Font metaFont = FontFactory.getFont(fontFamily, Math.max(7f, baseFontSize - 1.2f), new Color(71, 85, 105));
        Font italicNoteFont = FontFactory.getFont(italicFontFamily, Math.max(7.5f, baseFontSize - 1f), new Color(51, 65, 85));
        Font bannerFont = FontFactory.getFont(boldFontFamily, baseFontSize + 2f, isMinimal ? Color.BLACK : Color.WHITE);
        Font panelBannerFont = FontFactory.getFont(boldFontFamily, baseFontSize + 0.5f, isMinimal ? Color.BLACK : Color.WHITE);
        Font labelFont = FontFactory.getFont(boldFontFamily, Math.max(7.5f, baseFontSize - 0.8f), new Color(30, 41, 59));
        Font valueFont = FontFactory.getFont(fontFamily, baseFontSize, Color.BLACK);
        Font boldValueFont = FontFactory.getFont(boldFontFamily, baseFontSize, Color.BLACK);
        Font tableHeaderFont = FontFactory.getFont(boldFontFamily, Math.max(7.5f, baseFontSize - 0.5f), isMinimal ? Color.BLACK : Color.WHITE);
        Font highFlagFont = FontFactory.getFont(boldFontFamily, baseFontSize, new Color(180, 35, 24));
        Font lowFlagFont = FontFactory.getFont(boldFontFamily, baseFontSize, new Color(18, 92, 168));
        Font normalFlagFont = FontFactory.getFont(fontFamily, baseFontSize, new Color(24, 121, 78));

        // 1. Header branding table (logo + lab title/subtitle + accreditation badge)
        String laboratoryName = value(order, "laboratory_name", "Laboratory");
        String reportHeader = style.path("headerText").asText(value(order, "report_header", ""));
        String displayLabName = reportHeader.isBlank() ? laboratoryName : reportHeader;
        String reportSubtitle = style.path("reportSubtitle").asText("Advanced Pathology & Clinical Laboratory");
        String accreditation = style.path("accreditationText").asText("");

        PdfPTable brandTable = new PdfPTable(3);
        brandTable.setWidthPercentage(100);
        brandTable.setWidths(new float[]{1.4f, 4.4f, 1.4f});

        PdfPCell logoCell = new PdfPCell();
        logoCell.setBorder(Rectangle.NO_BORDER);
        logoCell.setVerticalAlignment(Element.ALIGN_MIDDLE);
        String logoSource = style.path("logoDataUrl").asText("").trim();
        if (logoSource.isBlank()) {
            logoSource = value(order, "report_logo_url", "").trim();
        }
        if (!logoSource.isBlank()) {
            try {
                Image logo = null;
                if (logoSource.startsWith("data:image/") && logoSource.contains(";base64,")) {
                    String b64 = logoSource.substring(logoSource.indexOf(";base64,") + 8);
                    byte[] imgBytes = java.util.Base64.getDecoder().decode(b64);
                    if (imgBytes.length > 0 && imgBytes.length <= 600 * 1024) {
                        logo = Image.getInstance(imgBytes);
                    }
                } else if (logoSource.startsWith("https://") || logoSource.startsWith("http://")) {
                    logo = Image.getInstance(java.net.URI.create(logoSource).toURL());
                } else {
                    String expectedPrefix = "tenants/" + tenantId + "/";
                    if (logoSource.startsWith(expectedPrefix)) {
                        Path logoPath = storageRoot.resolve(logoSource).normalize();
                        if (logoPath.startsWith(storageRoot) && Files.isRegularFile(logoPath)) {
                            logo = Image.getInstance(Files.readAllBytes(logoPath));
                        }
                    }
                }
                if (logo != null) {
                    logo.scaleToFit(95, 48);
                    logo.setAlignment(Element.ALIGN_LEFT);
                    logoCell.addElement(logo);
                }
            } catch (Exception ignored) {
                // Keep PDF generation resilient if logo image is invalid or unreachable
            }
        }
        brandTable.addCell(logoCell);

        PdfPCell titleCenterCell = new PdfPCell();
        titleCenterCell.setBorder(Rectangle.NO_BORDER);
        titleCenterCell.setVerticalAlignment(Element.ALIGN_MIDDLE);
        Paragraph labTitleP = new Paragraph(displayLabName, labFont);
        labTitleP.setAlignment(Element.ALIGN_CENTER);
        titleCenterCell.addElement(labTitleP);
        if (!reportSubtitle.isBlank()) {
            Paragraph subP = new Paragraph(reportSubtitle, subFont);
            subP.setAlignment(Element.ALIGN_CENTER);
            titleCenterCell.addElement(subP);
        }
        brandTable.addCell(titleCenterCell);

        PdfPCell badgeCell = new PdfPCell();
        badgeCell.setBorder(Rectangle.NO_BORDER);
        badgeCell.setVerticalAlignment(Element.ALIGN_MIDDLE);
        badgeCell.setHorizontalAlignment(Element.ALIGN_RIGHT);
        if (!accreditation.isBlank()) {
            Paragraph accP = new Paragraph(accreditation, labelFont);
            accP.setAlignment(Element.ALIGN_RIGHT);
            badgeCell.addElement(accP);
        }
        brandTable.addCell(badgeCell);
        document.add(brandTable);

        String laboratoryAddress = value(order, "laboratory_address", value(order, "branch_address", ""));
        String laboratoryPhone = value(order, "laboratory_phone", value(order, "branch_phone", ""));
        String laboratoryEmail = value(order, "laboratory_email", value(order, "branch_email", ""));
        String registration = value(order, "registration_number", "");
        String gstin = value(order, "gstin", "");
        Paragraph contactBar = new Paragraph(
            joinNonBlank("  |  ", List.of(
                laboratoryAddress,
                laboratoryPhone.isBlank() ? "" : "Ph: " + laboratoryPhone,
                laboratoryEmail.isBlank() ? "" : "Email: " + laboratoryEmail,
                registration.isBlank() ? "" : "Reg: " + registration,
                gstin.isBlank() ? "" : "GSTIN: " + gstin
            )),
            metaFont
        );
        contactBar.setAlignment(Element.ALIGN_CENTER);
        contactBar.setSpacingBefore(3);
        contactBar.setSpacingAfter(6);
        document.add(contactBar);

        // 2. Report title banner
        String reportTitle = style.path("reportTitle").asText("LABORATORY REPORT");
        if (!isAuthorized) {
            reportTitle = reportTitle + " (DRAFT PREVIEW - NOT AUTHORIZED)";
        }
        PdfPTable bannerTable = new PdfPTable(1);
        bannerTable.setWidthPercentage(100);
        PdfPCell bannerCell = new PdfPCell(new Phrase(reportTitle, bannerFont));
        bannerCell.setHorizontalAlignment(Element.ALIGN_CENTER);
        bannerCell.setPadding(6);
        if (isMinimal) {
            bannerCell.setBackgroundColor(Color.WHITE);
            bannerCell.setBorder(Rectangle.TOP | Rectangle.BOTTOM);
            bannerCell.setBorderWidth(1.2f);
            bannerCell.setBorderColor(Color.BLACK);
        } else {
            bannerCell.setBackgroundColor(accentColor);
            bannerCell.setBorder(Rectangle.NO_BORDER);
        }
        bannerTable.addCell(bannerCell);
        document.add(bannerTable);

        // 3. Patient & Sample Metadata Card
        Color borderColor = new Color(203, 213, 225);
        if ("classic_clinical".equals(themeKey) || "minimal_monochrome".equals(themeKey)) { patientColumns = 2; }
        PdfPTable patientTable = new PdfPTable(patientColumns);
        patientTable.setWidthPercentage(100);
        patientTable.setSpacingBefore(8);
        patientTable.setSpacingAfter(10);

        String doctorDisplay = value(order, "doctor_name", "-")
            + (value(order, "doctor_registration", "").isBlank() ? "" : " (" + value(order, "doctor_registration", "") + ")");
        String ageSex = calculateAge(order.get("date_of_birth")) + " / " + value(order, "sex", "-");

        if (patientColumns == 2) {
            addKeyValueRow(patientTable, "Patient Name", value(order, "patient_name", "-"),
                "Report / Order No.", value(order, "order_number", "-"), labelFont, boldValueFont, borderColor);
            addKeyValueRow(patientTable, "Age / Sex", ageSex,
                "Sample ID", value(order, "sample_barcode", "-"), labelFont, valueFont, borderColor);
            addKeyValueRow(patientTable, "Patient ID", value(order, "patient_number", "-"),
                "Sample Type", value(order, "specimen_type", "-"), labelFont, valueFont, borderColor);
            addKeyValueRow(patientTable, "Ref. Doctor", doctorDisplay,
                "Collection Date", formatTimestamp(order.get("collected_at")), labelFont, valueFont, borderColor);
            addKeyValueRow(patientTable, "Phone", value(order, "patient_phone", "-"),
                "Report Date", formatTimestamp(authorizedAt != null ? authorizedAt : order.get("received_at")), labelFont, valueFont, borderColor);
        } else {
            addGridInfoCell(patientTable, "Patient Name", value(order, "patient_name", "-"), labelFont, boldValueFont, borderColor);
            addGridInfoCell(patientTable, "Patient ID", value(order, "patient_number", "-"), labelFont, valueFont, borderColor);
            addGridInfoCell(patientTable, "Age / Sex", ageSex, labelFont, valueFont, borderColor);
            addGridInfoCell(patientTable, "Phone", value(order, "patient_phone", "-"), labelFont, valueFont, borderColor);
            addGridInfoCell(patientTable, "Ref. Doctor", doctorDisplay, labelFont, valueFont, borderColor);
            addGridInfoCell(patientTable, "Order No.", value(order, "order_number", "-"), labelFont, boldValueFont, borderColor);
            addGridInfoCell(patientTable, "Sample / Type", value(order, "sample_barcode", "-") + " (" + value(order, "specimen_type", "-") + ")", labelFont, valueFont, borderColor);
            addGridInfoCell(patientTable, "Collected / Reported", formatTimestamp(order.get("collected_at")) + " / " + formatTimestamp(authorizedAt), labelFont, valueFont, borderColor);
        }
        document.add(patientTable);

        // 4. Panel-grouped results tables (repeating headers across pages)
        List<ParamRow> paramRows = loadOrderParameters(tenantId, orderId);
        Color stripeColor = isMinimal ? Color.WHITE : new Color(248, 250, 252);

        String activeTestName = null;
        PdfPTable currentTable = null;
        int rowIndex = 0;

        for (ParamRow row : paramRows) {
            if (!row.testName().equals(activeTestName)) {
                if (currentTable != null) {
                    document.add(currentTable);
                }
                activeTestName = row.testName();
                rowIndex = 0;

                PdfPTable sectionBar = new PdfPTable(1);
                sectionBar.setWidthPercentage(100);
                sectionBar.setSpacingBefore(6);
                PdfPCell secCell = new PdfPCell(new Phrase(activeTestName.toUpperCase(Locale.ROOT), panelBannerFont));
                secCell.setPadding(5.5f);
                if (isMinimal) {
                    secCell.setBackgroundColor(Color.WHITE);
                    secCell.setBorder(Rectangle.BOTTOM);
                    secCell.setBorderColor(Color.BLACK);
                    secCell.setBorderWidth(1f);
                } else {
                    secCell.setBackgroundColor(accentColor);
                    secCell.setBorder(Rectangle.NO_BORDER);
                }
                sectionBar.addCell(secCell);
                document.add(sectionBar);

                currentTable = showRemarkColumn ? new PdfPTable(6) : new PdfPTable(5);
                currentTable.setWidthPercentage(100);
                currentTable.setWidths(showRemarkColumn
                    ? new float[]{2.9f, 1.2f, 1.0f, 1.9f, 1.0f, 1.9f}
                    : new float[]{3.4f, 1.4f, 1.2f, 2.3f, 1.1f});
                currentTable.setHeaderRows(1);

                List<String> headings = showRemarkColumn
                    ? List.of("Investigation (Parameter)", "Result", "Unit", "Reference Range", "Flag", "Remark")
                    : List.of("Investigation (Parameter)", "Result", "Unit", "Reference Range", "Flag");

                for (String heading : headings) {
                    PdfPCell hCell = new PdfPCell(new Phrase(heading, tableHeaderFont));
                    hCell.setPadding(5.5f);
                    if (isMinimal) {
                        hCell.setBackgroundColor(Color.WHITE);
                        hCell.setBorder(Rectangle.BOTTOM);
                        hCell.setBorderColor(Color.BLACK);
                    } else {
                        hCell.setBackgroundColor(tableHeaderColor);
                        hCell.setBorderColor(tableHeaderColor);
                    }
                    if ("Flag".equals(heading)) {
                        hCell.setHorizontalAlignment(Element.ALIGN_CENTER);
                    }
                    currentTable.addCell(hCell);
                }
            }

            Color rowBg = (rowIndex++ % 2 == 1) ? stripeColor : Color.WHITE;
            String flagText = row.flag();
            boolean abnormal = List.of("HIGH", "LOW", "ABNORMAL", "CRITICAL").contains(flagText);
            Font resultFont = abnormal ? ("LOW".equals(flagText) ? lowFlagFont : highFlagFont) : boldValueFont;
            Font flagFont = switch (flagText) {
                case "HIGH", "ABNORMAL", "CRITICAL" -> highFlagFont;
                case "LOW" -> lowFlagFont;
                case "NORMAL" -> normalFlagFont;
                default -> valueFont;
            };

            currentTable.addCell(styledCell(row.parameterName(), boldValueFont, rowBg, borderColor, Element.ALIGN_LEFT));
            currentTable.addCell(styledCell(row.resultText(), resultFont, rowBg, borderColor, Element.ALIGN_LEFT));
            currentTable.addCell(styledCell(row.unit(), valueFont, rowBg, borderColor, Element.ALIGN_LEFT));
            currentTable.addCell(styledCell(row.referenceRange(), valueFont, rowBg, borderColor, Element.ALIGN_LEFT));
            currentTable.addCell(styledCell("NORMAL".equals(flagText) ? "-" : flagText, flagFont, rowBg, borderColor, Element.ALIGN_CENTER));
            if (showRemarkColumn) {
                currentTable.addCell(styledCell(row.remark(), valueFont, rowBg, borderColor, Element.ALIGN_LEFT));
            }
        }
        if (currentTable != null) {
            document.add(currentTable);
        }

        // 5. Interpretation & Clinical Remarks Box
        var remarks = loadClinicalRemarks(tenantId, orderId);
        if (showInterpretation) {
            PdfPTable interpBox = new PdfPTable(1);
            interpBox.setWidthPercentage(100);
            interpBox.setSpacingBefore(10);
            PdfPCell interpCell = new PdfPCell();
            interpCell.setBackgroundColor(softTint);
            interpCell.setBorderColor(borderColor);
            interpCell.setPadding(8);
            interpCell.addElement(new Paragraph("Interpretation", labelFont));
            if (remarks.isEmpty()) {
                interpCell.addElement(new Paragraph("• Correlate clinically with patient history and physical findings.", valueFont));
            } else {
                for (var item : remarks) {
                    interpCell.addElement(new Paragraph(
                        "• " + value(item, "test_name", "Observation") + ": " + value(item, "professional_comment", ""),
                        valueFont
                    ));
                }
            }
            interpBox.addCell(interpCell);
            document.add(interpBox);
        }

        Paragraph clinicalNote = new Paragraph(
            "Note: The above results should be interpreted by a qualified medical practitioner in the context of clinical findings.",
            italicNoteFont
        );
        clinicalNote.setSpacingBefore(8);
        clinicalNote.setSpacingAfter(12);
        document.add(clinicalNote);

        // 6. Verification QR + Dual Signatures Block
        PdfPTable footerGrid = new PdfPTable(3);
        footerGrid.setWidthPercentage(100);
        footerGrid.setWidths(new float[]{1.6f, 2.2f, 2.4f});
        footerGrid.setKeepTogether(true);

        PdfPCell qrCell = new PdfPCell();
        qrCell.setBorder(Rectangle.NO_BORDER);
        qrCell.setVerticalAlignment(Element.ALIGN_BOTTOM);
        if (showQrCode) {
            Image qrImg = createVerificationMatrixImage(verificationCode + "|" + reportId);
            qrImg.scaleAbsolute(54, 54);
            qrCell.addElement(qrImg);
            qrCell.addElement(new Paragraph("Scan to verify this report", metaFont));
            qrCell.addElement(new Paragraph("Code: " + verificationCode.substring(0, Math.min(12, verificationCode.length())), metaFont));
        }
        footerGrid.addCell(qrCell);

        PdfPCell techCell = new PdfPCell();
        techCell.setBorder(Rectangle.NO_BORDER);
        techCell.setVerticalAlignment(Element.ALIGN_BOTTOM);
        if (showTechnicianSignatory) {
            String techName = style.path("technicianName").asText("Lab Technician");
            String techTitle = style.path("technicianTitle").asText("Laboratory Technician");
            Paragraph tLabel = new Paragraph("Technician", metaFont);
            tLabel.setAlignment(Element.ALIGN_CENTER);
            Paragraph tName = new Paragraph(techName, boldValueFont);
            tName.setAlignment(Element.ALIGN_CENTER);
            Paragraph tTitle = new Paragraph(techTitle, metaFont);
            tTitle.setAlignment(Element.ALIGN_CENTER);
            techCell.addElement(tLabel);
            techCell.addElement(tName);
            techCell.addElement(tTitle);
        }
        footerGrid.addCell(techCell);

        PdfPCell sigCell = new PdfPCell();
        sigCell.setBorder(Rectangle.NO_BORDER);
        sigCell.setVerticalAlignment(Element.ALIGN_BOTTOM);
        int sigAlign = switch (style.path("signatureAlignment").asText("RIGHT")) {
            case "LEFT" -> Element.ALIGN_LEFT;
            case "CENTER" -> Element.ALIGN_CENTER;
            default -> Element.ALIGN_RIGHT;
        };
        String signatory = value(order, "report_signatory", "Authorized Laboratory Professional");
        Paragraph sigLine = new Paragraph("________________________", metaFont);
        sigLine.setAlignment(sigAlign);
        Paragraph sigName = new Paragraph(signatory, boldValueFont);
        sigName.setAlignment(sigAlign);
        Paragraph sigDate = new Paragraph(
            isAuthorized ? "Authorized on: " + formatTimestamp(authorizedAt) : "Not yet authorized",
            metaFont
        );
        sigDate.setAlignment(sigAlign);
        sigCell.addElement(sigLine);
        sigCell.addElement(sigName);
        sigCell.addElement(sigDate);
        footerGrid.addCell(sigCell);

        document.add(footerGrid);
        document.close();
        return output.toByteArray();
    }

    private ResolvedTemplate resolveTemplate(UUID tenantId, UUID templateId, String themeKey) throws Exception {
        if (templateId != null) {
            var rows = jdbc.queryForList(
                """
                SELECT id, name, version_number, COALESCE(theme_key, 'modern_teal') AS theme_key,
                       template_json::text AS template_json
                FROM report_templates
                WHERE id = ? AND tenant_id = ? AND active = true
                """,
                templateId, tenantId
            );
            if (!rows.isEmpty()) {
                var r = rows.get(0);
                return new ResolvedTemplate(
                    (UUID) r.get("id"), String.valueOf(r.get("name")),
                    ((Number) r.get("version_number")).intValue(),
                    String.valueOf(r.get("theme_key")),
                    objectMapper.readTree(String.valueOf(r.get("template_json")))
                );
            }
        }
        if (themeKey != null && !themeKey.isBlank()) {
            var rows = jdbc.queryForList(
                """
                SELECT id, name, version_number, COALESCE(theme_key, 'modern_teal') AS theme_key,
                       template_json::text AS template_json
                FROM report_templates
                WHERE tenant_id = ? AND active = true AND lower(theme_key) = lower(?)
                ORDER BY is_default DESC, updated_at DESC
                LIMIT 1
                """,
                tenantId, themeKey.trim()
            );
            if (!rows.isEmpty()) {
                var r = rows.get(0);
                return new ResolvedTemplate(
                    (UUID) r.get("id"), String.valueOf(r.get("name")),
                    ((Number) r.get("version_number")).intValue(),
                    String.valueOf(r.get("theme_key")),
                    objectMapper.readTree(String.valueOf(r.get("template_json")))
                );
            }
            var fallback = TemplateController.builtInConfiguration(themeKey);
            return new ResolvedTemplate(
                null, themeKey, 1, themeKey.toLowerCase(Locale.ROOT),
                objectMapper.valueToTree(fallback)
            );
        }

        var rows = jdbc.queryForList(
            """
            SELECT id, name, version_number, COALESCE(theme_key, 'modern_teal') AS theme_key,
                   template_json::text AS template_json
            FROM report_templates
            WHERE tenant_id = ? AND active = true AND is_default = true
            ORDER BY updated_at DESC
            LIMIT 1
            """,
            tenantId
        );
        if (!rows.isEmpty()) {
            var r = rows.get(0);
            return new ResolvedTemplate(
                (UUID) r.get("id"), String.valueOf(r.get("name")),
                ((Number) r.get("version_number")).intValue(),
                String.valueOf(r.get("theme_key")),
                objectMapper.readTree(String.valueOf(r.get("template_json")))
            );
        }
        var fallback = TemplateController.builtInConfiguration("modern_teal");
        return new ResolvedTemplate(null, "Modern teal", 1, "modern_teal", objectMapper.valueToTree(fallback));
    }

    private Image createVerificationMatrixImage(String seed) throws Exception {
        byte[] hash = MessageDigest.getInstance("SHA-256").digest(seed.getBytes(StandardCharsets.UTF_8));
        int size = 21;
        int scale = 4;
        BufferedImage img = new BufferedImage(size * scale, size * scale, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = img.createGraphics();
        g.setColor(Color.WHITE);
        g.fillRect(0, 0, size * scale, size * scale);
        g.setColor(Color.BLACK);

        drawFinder(g, 0, 0, scale);
        drawFinder(g, size - 7, 0, scale);
        drawFinder(g, 0, size - 7, scale);

        int bit = 0;
        for (int y = 0; y < size; y++) {
            for (int x = 0; x < size; x++) {
                boolean inFinder = (x < 8 && y < 8) || (x >= size - 8 && y < 8) || (x < 8 && y >= size - 8);
                if (inFinder) continue;
                int b = hash[(bit / 8) % hash.length] & 0xFF;
                boolean dark = ((b >> (bit % 8)) & 1) == 1;
                bit++;
                if (dark) {
                    g.fillRect(x * scale, y * scale, scale, scale);
                }
            }
        }
        g.dispose();
        ByteArrayOutputStream png = new ByteArrayOutputStream();
        ImageIO.write(img, "png", png);
        return Image.getInstance(png.toByteArray());
    }

    private static void drawFinder(Graphics2D g, int ox, int oy, int scale) {
        g.setColor(Color.BLACK);
        g.fillRect(ox * scale, oy * scale, 7 * scale, 7 * scale);
        g.setColor(Color.WHITE);
        g.fillRect((ox + 1) * scale, (oy + 1) * scale, 5 * scale, 5 * scale);
        g.setColor(Color.BLACK);
        g.fillRect((ox + 2) * scale, (oy + 2) * scale, 3 * scale, 3 * scale);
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

    private List<?> loadOrderParametersRaw(UUID tenantId, UUID orderId) {
        return jdbc.queryForList(
            """
            SELECT t.name AS test_name, tp.name AS parameter_name,
                   COALESCE(rp.unit_snapshot, tp.unit) AS unit,
                   rp.numeric_value, rp.textual_value, rp.flag, rp.remark,
                   rp.range_snapshot, tr.status AS result_status,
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
                  AND (r.age_min_months IS NULL OR (p.date_of_birth IS NOT NULL AND r.age_min_months <=
                      (EXTRACT(YEAR FROM age(CURRENT_DATE, p.date_of_birth)) * 12
                       + EXTRACT(MONTH FROM age(CURRENT_DATE, p.date_of_birth)))))
                  AND (r.age_max_months IS NULL OR (p.date_of_birth IS NOT NULL AND r.age_max_months >=
                      (EXTRACT(YEAR FROM age(CURRENT_DATE, p.date_of_birth)) * 12
                       + EXTRACT(MONTH FROM age(CURRENT_DATE, p.date_of_birth)))))
                ORDER BY (r.sex IS NOT NULL) DESC, (r.age_min_months IS NOT NULL) DESC
                LIMIT 1
            ) rr ON true
            WHERE o.id = ? AND o.tenant_id = ?
            ORDER BY t.name, tp.sort_order, tp.name
            """,
            orderId, tenantId
        );
    }

    private List<ParamRow> loadOrderParameters(UUID tenantId, UUID orderId) {
        var raw = jdbc.queryForList(
            """
            SELECT t.name AS test_name, tp.name AS parameter_name,
                   COALESCE(rp.unit_snapshot, tp.unit) AS unit,
                   rp.numeric_value, rp.textual_value, rp.flag, rp.remark,
                   rp.range_snapshot, rr.textual_range, rr.low_value, rr.high_value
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
                  AND (r.age_min_months IS NULL OR (p.date_of_birth IS NOT NULL AND r.age_min_months <=
                      (EXTRACT(YEAR FROM age(CURRENT_DATE, p.date_of_birth)) * 12
                       + EXTRACT(MONTH FROM age(CURRENT_DATE, p.date_of_birth)))))
                  AND (r.age_max_months IS NULL OR (p.date_of_birth IS NOT NULL AND r.age_max_months >=
                      (EXTRACT(YEAR FROM age(CURRENT_DATE, p.date_of_birth)) * 12
                       + EXTRACT(MONTH FROM age(CURRENT_DATE, p.date_of_birth)))))
                ORDER BY (r.sex IS NOT NULL) DESC, (r.age_min_months IS NOT NULL) DESC
                LIMIT 1
            ) rr ON true
            WHERE o.id = ? AND o.tenant_id = ?
            ORDER BY t.name, tp.sort_order, tp.name
            """,
            orderId, tenantId
        );
        List<ParamRow> rows = new ArrayList<>();
        for (var m : raw) {
            String resText = m.get("numeric_value") != null
                ? String.valueOf(m.get("numeric_value"))
                : (m.get("textual_value") == null ? "-" : String.valueOf(m.get("textual_value")));
            String flagText = m.get("flag") == null ? "-" : String.valueOf(m.get("flag")).trim().toUpperCase();
            rows.add(new ParamRow(
                value(m, "test_name", "Laboratory Investigation"),
                value(m, "parameter_name", "-"),
                value(m, "unit", "-"),
                resText,
                referenceRange(m),
                flagText,
                value(m, "remark", "-")
            ));
        }
        return rows;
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

    private static void addKeyValueRow(
        PdfPTable table, String leftLabel, String leftValue,
        String rightLabel, String rightValue,
        Font labelFont, Font valueFont, Color borderColor
    ) {
        PdfPCell left = new PdfPCell();
        left.setBorderColor(borderColor);
        left.setPadding(5);
        Phrase lp = new Phrase();
        lp.add(new Phrase(leftLabel + ": ", labelFont));
        lp.add(new Phrase(leftValue, valueFont));
        left.addElement(lp);
        table.addCell(left);

        PdfPCell right = new PdfPCell();
        right.setBorderColor(borderColor);
        right.setPadding(5);
        Phrase rp = new Phrase();
        rp.add(new Phrase(rightLabel + ": ", labelFont));
        rp.add(new Phrase(rightValue, valueFont));
        right.addElement(rp);
        table.addCell(right);
    }

    private static void addGridInfoCell(
        PdfPTable table, String label, String val,
        Font labelFont, Font valueFont, Color borderColor
    ) {
        PdfPCell cell = new PdfPCell();
        cell.setBorderColor(borderColor);
        cell.setPadding(5);
        cell.addElement(new Paragraph(label, labelFont));
        cell.addElement(new Paragraph(val, valueFont));
        table.addCell(cell);
    }

    private static PdfPCell styledCell(String text, Font font, Color bg, Color borderColor, int alignment) {
        PdfPCell cell = new PdfPCell(new Phrase(text, font));
        cell.setBackgroundColor(bg);
        cell.setBorderColor(borderColor);
        cell.setPadding(5);
        cell.setHorizontalAlignment(alignment);
        cell.setVerticalAlignment(Element.ALIGN_MIDDLE);
        return cell;
    }

    private static String value(Map<String, Object> map, String key, String fallback) {
        Object val = map.get(key);
        if (val == null) return fallback;
        String text = String.valueOf(val).trim();
        return text.isEmpty() ? fallback : text;
    }

    private static String joinNonBlank(String sep, List<String> parts) {
        return parts.stream().filter(s -> s != null && !s.isBlank()).collect(java.util.stream.Collectors.joining(sep));
    }

    private static String calculateAge(Object dateOfBirth) {
        if (dateOfBirth == null) return "-";
        try {
            LocalDate birthDate = dateOfBirth instanceof java.sql.Date sqlDate
                ? sqlDate.toLocalDate()
                : LocalDate.parse(String.valueOf(dateOfBirth).substring(0, 10));
            Period period = Period.between(birthDate, LocalDate.now());
            if (period.getYears() > 0) return period.getYears() + " Years";
            if (period.getMonths() > 0) return period.getMonths() + " Months";
            return period.getDays() + " Days";
        } catch (Exception ex) {
            return "-";
        }
    }

    private static String formatTimestamp(Object timestamp) {
        if (timestamp == null) return "-";
        try {
            if (timestamp instanceof java.sql.Timestamp sqlTimestamp) {
                return sqlTimestamp.toLocalDateTime().format(DateTimeFormatter.ofPattern("dd MMM yyyy, hh:mm a"));
            }
            String text = String.valueOf(timestamp).replace('T', ' ');
            return text.length() >= 16 ? text.substring(0, 16) : text;
        } catch (Exception ex) {
            return String.valueOf(timestamp);
        }
    }

    private static String referenceRange(Map<String, Object> parameter) {
        Object snap = parameter.get("range_snapshot");
        if (snap != null && !String.valueOf(snap).isBlank() && !"Lab configured".equalsIgnoreCase(String.valueOf(snap))) {
            return String.valueOf(snap);
        }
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

    private static Color parseColor(String value, Color fallback) {
        try {
            if (value == null || !value.matches("#[0-9a-fA-F]{6}")) return fallback;
            return Color.decode(value);
        } catch (NumberFormatException ex) {
            return fallback;
        }
    }

    private static String sha256Hex(String text) throws Exception {
        return sha256Hex(text.getBytes(StandardCharsets.UTF_8));
    }

    private static String sha256Hex(byte[] bytes) throws Exception {
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
    }

    @GetMapping("/{reportId}/access-log")
    @Transactional
    public ResponseEntity<?> logAccess(
        @AuthenticationPrincipal LabCarePrincipal principal,
        @PathVariable UUID reportId
    ) {
        Integer count = jdbc.queryForObject(
            "SELECT COUNT(*) FROM medical_reports WHERE id = ? AND tenant_id = ?",
            Integer.class, reportId, principal.tenantId()
        );
        if (count == null || count == 0) {
            throw new EntityNotFoundException("Report not found");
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
        @RequestParam(defaultValue = "false") boolean inline,
        @RequestParam(defaultValue = "false") boolean refresh
    ) {
        var report = jdbc.queryForMap(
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
            throw new EntityNotFoundException("Authorized PDF not found");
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