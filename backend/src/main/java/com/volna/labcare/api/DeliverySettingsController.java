package com.volna.labcare.api;

import com.volna.labcare.security.LabCarePrincipal;
import java.util.Map;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/administration/delivery")
public class DeliverySettingsController {

    private final JdbcTemplate jdbc;

    public DeliverySettingsController(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @GetMapping
    public Map<String, Object> get(@AuthenticationPrincipal LabCarePrincipal principal) {
        jdbc.update(
            "INSERT INTO delivery_settings(tenant_id) VALUES (?) ON CONFLICT (tenant_id) DO NOTHING",
            principal.tenantId()
        );
        return jdbc.queryForMap(
            """
            SELECT whatsapp_enabled, COALESCE(whatsapp_phone_number_id,'') AS whatsapp_phone_number_id,
                   COALESCE(whatsapp_template_name,'') AS whatsapp_template_name,
                   email_enabled, COALESCE(email_sender,'') AS email_sender,
                   COALESCE(email_sender_name,'') AS email_sender_name,
                   COALESCE(smtp_host,'') AS smtp_host, smtp_port,
                   COALESCE(smtp_username,'') AS smtp_username, smtp_use_tls,
                   automatic_delivery
            FROM delivery_settings WHERE tenant_id = ?
            """,
            principal.tenantId()
        );
    }

    @PutMapping
    @Transactional
    public Map<String, Object> update(
        @AuthenticationPrincipal LabCarePrincipal principal,
        @RequestBody Map<String, Object> request
    ) {
        Integer smtpPort = request.get("smtpPort") instanceof Number number
            ? number.intValue()
            : null;
        jdbc.update(
            """
            INSERT INTO delivery_settings(
                tenant_id, whatsapp_enabled, whatsapp_phone_number_id,
                whatsapp_template_name, email_enabled, email_sender, email_sender_name,
                smtp_host, smtp_port, smtp_username, smtp_use_tls, automatic_delivery
            ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
            ON CONFLICT (tenant_id) DO UPDATE SET
                whatsapp_enabled = EXCLUDED.whatsapp_enabled,
                whatsapp_phone_number_id = EXCLUDED.whatsapp_phone_number_id,
                whatsapp_template_name = EXCLUDED.whatsapp_template_name,
                email_enabled = EXCLUDED.email_enabled,
                email_sender = EXCLUDED.email_sender,
                email_sender_name = EXCLUDED.email_sender_name,
                smtp_host = EXCLUDED.smtp_host,
                smtp_port = EXCLUDED.smtp_port,
                smtp_username = EXCLUDED.smtp_username,
                smtp_use_tls = EXCLUDED.smtp_use_tls,
                automatic_delivery = EXCLUDED.automatic_delivery,
                updated_at = CURRENT_TIMESTAMP
            """,
            principal.tenantId(),
            Boolean.TRUE.equals(request.get("whatsappEnabled")),
            request.get("whatsappPhoneNumberId"),
            request.get("whatsappTemplateName"),
            Boolean.TRUE.equals(request.get("emailEnabled")),
            request.get("emailSender"),
            request.get("emailSenderName"),
            request.get("smtpHost"),
            smtpPort,
            request.get("smtpUsername"),
            !Boolean.FALSE.equals(request.get("smtpUseTls")),
            Boolean.TRUE.equals(request.get("automaticDelivery"))
        );
        return Map.of("updated", true);
    }
}
