package com.volna.labcare.api;

import com.volna.labcare.security.LabCarePrincipal;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

@RestController
@RequestMapping("/api/administration/report-logo")
public class ReportLogoController {

    private final JdbcTemplate jdbc;
    private final Path storageRoot;

    public ReportLogoController(
        JdbcTemplate jdbc,
        @Value("${labcare.storage.directory:./data}") String storageDirectory
    ) {
        this.jdbc = jdbc;
        this.storageRoot = Path.of(storageDirectory).toAbsolutePath().normalize();
    }

    @PostMapping(consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public Map<String, Object> upload(
        @AuthenticationPrincipal LabCarePrincipal principal,
        @RequestPart("file") MultipartFile file
    ) throws IOException {
        if (file.isEmpty() || file.getSize() > 2 * 1024 * 1024) {
            throw new IllegalArgumentException("Select a logo image no larger than 2 MB");
        }
        String extension = switch (String.valueOf(file.getContentType())) {
            case "image/png" -> ".png";
            case "image/jpeg" -> ".jpg";
            default -> throw new IllegalArgumentException("Logo must be a PNG or JPEG image");
        };
        Path tenantDirectory = storageRoot.resolve("tenants").resolve(principal.tenantId().toString()).normalize();
        if (!tenantDirectory.startsWith(storageRoot)) {
            throw new IllegalArgumentException("Invalid laboratory storage location");
        }
        Files.createDirectories(tenantDirectory);
        String fileName = "report-logo-" + UUID.randomUUID() + extension;
        Path target = tenantDirectory.resolve(fileName);
        Files.write(target, file.getBytes());
        String relativePath = "tenants/" + principal.tenantId() + "/" + fileName;
        jdbc.update(
            "UPDATE tenant_settings SET report_logo_url = ?, updated_at = CURRENT_TIMESTAMP WHERE tenant_id = ?",
            relativePath, principal.tenantId()
        );
        return Map.of("stored", true, "fileName", fileName);
    }

    @GetMapping
    public ResponseEntity<ByteArrayResource> get(@AuthenticationPrincipal LabCarePrincipal principal) throws IOException {
        String relativePath = jdbc.queryForObject(
            "SELECT report_logo_url FROM tenant_settings WHERE tenant_id = ?",
            String.class, principal.tenantId()
        );
        if (relativePath == null || relativePath.isBlank()) {
            throw new jakarta.persistence.EntityNotFoundException("Laboratory logo not found");
        }
        Path logoPath = storageRoot.resolve(relativePath).normalize();
        if (!logoPath.startsWith(storageRoot) || !Files.isRegularFile(logoPath)) {
            throw new jakarta.persistence.EntityNotFoundException("Laboratory logo file not found");
        }
        MediaType contentType = relativePath.toLowerCase().endsWith(".png")
            ? MediaType.IMAGE_PNG
            : MediaType.IMAGE_JPEG;
        return ResponseEntity.ok()
            .cacheControl(CacheControl.noStore())
            .header(HttpHeaders.CONTENT_DISPOSITION, "inline")
            .contentType(contentType)
            .body(new ByteArrayResource(Files.readAllBytes(logoPath)));
    }
}
