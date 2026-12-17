package com.volna.labcare.api;

import com.volna.labcare.security.JwtService;
import com.volna.labcare.security.LabCarePrincipal;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Base64;
import java.util.Map;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/public")
public class AuthController {

    private final JdbcTemplate jdbc;
    private final JwtService jwtService;
    private final BCryptPasswordEncoder passwordEncoder = new BCryptPasswordEncoder();

    public AuthController(JdbcTemplate jdbc, JwtService jwtService) {
        this.jdbc = jdbc;
        this.jwtService = jwtService;
    }

    public record RegistrationRequest(
        @NotBlank String laboratoryName,
        @NotBlank String branchName,
        @NotBlank String ownerName,
        @Email @NotBlank String email,
        @NotBlank String password,
        String phone
    ) {}

    public record LoginRequest(@Email @NotBlank String email, @NotBlank String password) {}
    public record RefreshRequest(@NotBlank String refreshToken) {}

    private String createRefreshToken(LabCarePrincipal principal) {
        return createRefreshToken(principal, UUID.randomUUID());
    }

    private String createRefreshToken(LabCarePrincipal principal, UUID familyId) {
        byte[] bytes = new byte[48];
        new SecureRandom().nextBytes(bytes);
        String rawToken = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        jdbc.update(
            "INSERT INTO refresh_tokens(user_id, token_hash, expires_at, family_id) VALUES (?, ?, ?, ?)",
            principal.userId(), hash(rawToken),
            java.sql.Timestamp.from(Instant.now().plus(7, ChronoUnit.DAYS)), familyId
        );
        return rawToken;
    }

    private String hash(String token) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] hash = digest.digest(token.getBytes(StandardCharsets.UTF_8));
            StringBuilder hex = new StringBuilder();
            for (byte value : hash) hex.append(String.format("%02x", value));
            return hex.toString();
        } catch (Exception exception) {
            throw new IllegalStateException("Unable to hash refresh token", exception);
        }
    }

    @PostMapping("/register")
    @Transactional
    public Map<String, Object> register(@Valid @RequestBody RegistrationRequest request) {
        if (request.password().length() < 12) {
            throw new IllegalArgumentException("Password must be at least 12 characters");
        }
        Integer existingUsers = jdbc.queryForObject(
            "SELECT COUNT(*) FROM users WHERE lower(email) = ?",
            Integer.class,
            request.email().trim().toLowerCase()
        );
        if (existingUsers != null && existingUsers > 0) {
            throw new IllegalArgumentException("An account already exists with this email address");
        }
        String code = request.laboratoryName().trim().replaceAll("[^A-Za-z0-9]", "").toUpperCase();
        if (code.length() > 40) code = code.substring(0, 40);

        UUID tenantId = jdbc.queryForObject(
            "INSERT INTO tenants(name, code, phone, email) VALUES (?, ?, ?, ?) RETURNING id",
            UUID.class, request.laboratoryName().trim(), code + "-" + UUID.randomUUID().toString().substring(0, 8),
            request.phone(), request.email()
        );
        jdbc.update(
            "INSERT INTO tenant_settings(tenant_id) VALUES (?)",
            tenantId
        );
        UUID branchId = jdbc.queryForObject(
            "INSERT INTO branches(tenant_id, name, code, phone, email) VALUES (?, ?, 'MAIN', ?, ?) RETURNING id",
            UUID.class, tenantId, request.branchName().trim(), request.phone(), request.email()
        );
        UUID userId = jdbc.queryForObject(
            "INSERT INTO users(email, password_hash, full_name, phone) VALUES (?, ?, ?, ?) RETURNING id",
            UUID.class, request.email().trim().toLowerCase(), passwordEncoder.encode(request.password()),
            request.ownerName().trim(), request.phone()
        );
        UUID roleId = jdbc.queryForObject(
            "SELECT id FROM roles WHERE name = 'Laboratory Owner'",
            UUID.class
        );
        jdbc.update(
            "INSERT INTO user_memberships(user_id, tenant_id, branch_id, role_id) VALUES (?, ?, ?, ?)",
            userId, tenantId, branchId, roleId
        );

        LabCarePrincipal principal = new LabCarePrincipal(userId, tenantId, branchId, "Laboratory Owner");
        return Map.of(
            "token", jwtService.createToken(principal),
            "refreshToken", createRefreshToken(principal),
            "tenantId", tenantId.toString(),
            "branchId", branchId.toString()
        );
    }

    @PostMapping("/login")
    public Map<String, Object> login(@Valid @RequestBody LoginRequest request) {
        var result = jdbc.queryForList(
            """
            SELECT u.id AS user_id, u.password_hash, u.full_name, u.active,
                   m.tenant_id, m.branch_id, r.name AS role
            FROM users u
            JOIN user_memberships m ON m.user_id = u.id AND m.active = true
            JOIN roles r ON r.id = m.role_id
            WHERE lower(u.email) = ?
            LIMIT 1
            """,
            request.email().trim().toLowerCase()
        );
        if (result.isEmpty()) throw new org.springframework.security.authentication.BadCredentialsException("Invalid credentials");
        Map<String, Object> row = result.getFirst();
        if (!Boolean.TRUE.equals(row.get("active")) ||
            !passwordEncoder.matches(request.password(), (String) row.get("password_hash"))) {
            throw new org.springframework.security.authentication.BadCredentialsException("Invalid credentials");
        }
        LabCarePrincipal principal = new LabCarePrincipal(
            (UUID) row.get("user_id"),
            (UUID) row.get("tenant_id"),
            (UUID) row.get("branch_id"),
            (String) row.get("role")
        );
        return Map.of(
            "token", jwtService.createToken(principal),
            "refreshToken", createRefreshToken(principal),
            "tenantId", principal.tenantId().toString(),
            "branchId", principal.branchId() == null ? "" : principal.branchId().toString(),
            "role", principal.role(),
            "name", row.get("full_name")
        );
    }

    @PostMapping("/refresh")
    @Transactional
    public Map<String, Object> refresh(@Valid @RequestBody RefreshRequest request) {
        String hash = hash(request.refreshToken());
        var rows = jdbc.queryForList(
            """
            SELECT rt.id, rt.user_id, rt.family_id, rt.expires_at, rt.revoked_at,
                   u.full_name, u.active AS user_active, m.tenant_id, m.branch_id, r.name AS role
            FROM refresh_tokens rt
            JOIN users u ON u.id = rt.user_id
            JOIN user_memberships m ON m.user_id = u.id AND m.active = true
            JOIN roles r ON r.id = m.role_id
            WHERE rt.token_hash = ?
            LIMIT 1
            """,
            hash
        );
        if (rows.isEmpty()) throw new org.springframework.security.authentication.BadCredentialsException("Invalid refresh token");
        Map<String, Object> row = rows.getFirst();
        if (!Boolean.TRUE.equals(row.get("user_active"))) {
            throw new org.springframework.security.authentication.BadCredentialsException("Account disabled");
        }
        if (row.get("revoked_at") != null) {
            jdbc.update(
                "UPDATE refresh_tokens SET revoked_at = COALESCE(revoked_at, CURRENT_TIMESTAMP) WHERE family_id = ?",
                row.get("family_id")
            );
            throw new org.springframework.security.authentication.BadCredentialsException("Refresh token reuse detected");
        }
        if (((java.sql.Timestamp) row.get("expires_at")).toInstant().isBefore(Instant.now())) {
            throw new org.springframework.security.authentication.BadCredentialsException("Refresh token expired");
        }

        LabCarePrincipal principal = new LabCarePrincipal(
            (UUID) row.get("user_id"), (UUID) row.get("tenant_id"),
            (UUID) row.get("branch_id"), (String) row.get("role")
        );
        UUID familyId = (UUID) row.get("family_id");
        String rawToken = createRefreshToken(principal, familyId);
        jdbc.update(
            "UPDATE refresh_tokens SET revoked_at = CURRENT_TIMESTAMP, last_used_at = CURRENT_TIMESTAMP WHERE token_hash = ?",
            hash
        );
        return Map.of("token", jwtService.createToken(principal), "refreshToken", rawToken);
    }

    @PostMapping("/logout")
    public Map<String, Object> logout(@Valid @RequestBody RefreshRequest request) {
        String tokenHash = hash(request.refreshToken());
        jdbc.queryForList(
            "SELECT family_id FROM refresh_tokens WHERE token_hash = ?",
            tokenHash
        ).forEach(row -> jdbc.update(
            "UPDATE refresh_tokens SET revoked_at = COALESCE(revoked_at, CURRENT_TIMESTAMP) WHERE family_id = ?",
            row.get("family_id")
        ));
        return Map.of("loggedOut", true);
    }

    @PostMapping("/logout-all")
    public Map<String, Object> logoutAll(
        @org.springframework.security.core.annotation.AuthenticationPrincipal LabCarePrincipal principal
    ) {
        jdbc.update(
            "UPDATE refresh_tokens SET revoked_at = COALESCE(revoked_at, CURRENT_TIMESTAMP) WHERE user_id = ?",
            principal.userId()
        );
        return Map.of("loggedOutAllSessions", true);
    }

    public record PasswordResetRequest(@Email @NotBlank String email) {}
    public record PasswordResetCompleteRequest(
        @NotBlank String resetToken,
        @NotBlank String newPassword
    ) {}

    @PostMapping("/password-reset/request")
    public Map<String, Object> requestPasswordReset(@Valid @RequestBody PasswordResetRequest request) {
        var users = jdbc.queryForList(
            "SELECT id FROM users WHERE lower(email) = ? AND active = true",
            request.email().trim().toLowerCase()
        );
        if (!users.isEmpty()) {
            UUID userId = (UUID) users.getFirst().get("id");
            byte[] bytes = new byte[32];
            new SecureRandom().nextBytes(bytes);
            String rawToken = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
            String tokenHash = hash(rawToken);
            jdbc.update(
                "INSERT INTO password_reset_tokens(user_id, token_hash, expires_at) VALUES (?, ?, ?)",
                userId, tokenHash,
                java.sql.Timestamp.from(Instant.now().plus(30, ChronoUnit.MINUTES))
            );
            jdbc.update(
                """
                INSERT INTO notifications(tenant_id, recipient, channel, template, payload, status)
                SELECT m.tenant_id, u.email, 'EMAIL', 'PASSWORD_RESET',
                       jsonb_build_object('expiresMinutes', 30),
                       'QUEUED'
                FROM users u
                JOIN user_memberships m ON m.user_id = u.id AND m.active = true
                WHERE u.id = ?
                LIMIT 1
                """,
                userId
            );
        }
        return Map.of("message", "If the account exists, password reset instructions have been queued.");
    }

    @PostMapping("/password-reset/complete")
    @Transactional
    public Map<String, Object> completePasswordReset(@Valid @RequestBody PasswordResetCompleteRequest request) {
        if (request.newPassword().length() < 12) {
            throw new IllegalArgumentException("Password must be at least 12 characters");
        }
        String tokenHash = hash(request.resetToken());
        var rows = jdbc.queryForList(
            "SELECT id, user_id, expires_at, used_at FROM password_reset_tokens WHERE token_hash = ?",
            tokenHash
        );
        if (rows.isEmpty()) {
            throw new org.springframework.security.authentication.BadCredentialsException("Invalid reset token");
        }
        Map<String, Object> row = rows.getFirst();
        if (row.get("used_at") != null ||
            ((java.sql.Timestamp) row.get("expires_at")).toInstant().isBefore(Instant.now())) {
            throw new org.springframework.security.authentication.BadCredentialsException("Reset token expired");
        }
        UUID userId = (UUID) row.get("user_id");
        jdbc.update(
            "UPDATE users SET password_hash = ?, updated_at = CURRENT_TIMESTAMP WHERE id = ?",
            passwordEncoder.encode(request.newPassword()), userId
        );
        jdbc.update(
            "UPDATE password_reset_tokens SET used_at = CURRENT_TIMESTAMP WHERE id = ?",
            row.get("id")
        );
        jdbc.update(
            "UPDATE refresh_tokens SET revoked_at = COALESCE(revoked_at, CURRENT_TIMESTAMP) WHERE user_id = ?",
            userId
        );
        return Map.of("passwordReset", true);
    }
}
