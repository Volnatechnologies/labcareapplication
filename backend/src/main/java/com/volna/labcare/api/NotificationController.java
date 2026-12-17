package com.volna.labcare.api;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.volna.labcare.security.LabCarePrincipal;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/notifications")
public class NotificationController {

    private final JdbcTemplate jdbc;
    private final ObjectMapper objectMapper = new ObjectMapper();

    public NotificationController(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public record QueueRequest(
        @NotBlank String recipient,
        @NotBlank String channel,
        @NotBlank String template,
        Map<String, Object> payload
    ) {}

    @PostMapping
    @Transactional
    public Map<String, Object> queue(
        @AuthenticationPrincipal LabCarePrincipal principal,
        @Valid @RequestBody QueueRequest request
    ) throws Exception {
        if (!List.of("EMAIL","WHATSAPP").contains(request.channel().trim().toUpperCase())) {
            throw new IllegalArgumentException("Channel must be EMAIL or WHATSAPP");
        }
        UUID id = jdbc.queryForObject(
            "INSERT INTO notifications(tenant_id, recipient, channel, template, payload) VALUES (?, ?, ?, ?, CAST(? AS jsonb)) RETURNING id",
            UUID.class,
            principal.tenantId(), request.recipient(), request.channel(), request.template(),
            objectMapper.writeValueAsString(request.payload() == null ? Map.of() : request.payload())
        );
        return Map.of("id", id.toString(), "status", "QUEUED");
    }

    @GetMapping
    public List<Map<String, Object>> list(@AuthenticationPrincipal LabCarePrincipal principal) {
        return jdbc.queryForList(
            "SELECT id, recipient, channel, template, status, provider_message_id, created_at, sent_at FROM notifications WHERE tenant_id = ? ORDER BY created_at DESC",
            principal.tenantId()
        );
    }
}
