package com.volna.labcare.security;

import io.jsonwebtoken.Claims;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Date;
import java.util.UUID;
import javax.crypto.SecretKey;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

@Service
public class JwtService {

    private final SecretKey key;
    private final long expirationMinutes;

    public JwtService(
        @Value("${labcare.security.jwt-secret}") String secret,
        @Value("${labcare.security.jwt-expiration-minutes:30}") long expirationMinutes,
        @Value("${spring.profiles.active:}") String activeProfiles
    ) {
        if (activeProfiles.isBlank() &&
            ("local-development-secret-change-before-production-minimum-64-characters-123456".equals(secret)
                || secret.startsWith("replace-with-a-random"))) {
            throw new IllegalStateException(
                "LABCARE_JWT_SECRET must be set to a random secret of at least 64 bytes"
            );
        }
        if (secret.getBytes(StandardCharsets.UTF_8).length < 64) {
            throw new IllegalStateException("LABCARE_JWT_SECRET must contain at least 64 bytes");
        }
        this.key = Keys.hmacShaKeyFor(secret.getBytes(StandardCharsets.UTF_8));
        this.expirationMinutes = expirationMinutes;
    }

    public String createToken(LabCarePrincipal principal) {
        Instant now = Instant.now();
        Instant expiry = now.plusSeconds(expirationMinutes * 60);
        return Jwts.builder()
            .subject(principal.userId().toString())
            .claim("tenantId", principal.tenantId().toString())
            .claim("branchId", principal.branchId() == null ? null : principal.branchId().toString())
            .claim("role", principal.role())
            .issuedAt(Date.from(now))
            .expiration(Date.from(expiry))
            .signWith(key)
            .compact();
    }

    public LabCarePrincipal parse(String token) {
        Claims claims = Jwts.parser().verifyWith(key).build().parseSignedClaims(token).getPayload();
        UUID branchId = claims.get("branchId", String.class) == null
            ? null
            : UUID.fromString(claims.get("branchId", String.class));
        return new LabCarePrincipal(
            UUID.fromString(claims.getSubject()),
            UUID.fromString(claims.get("tenantId", String.class)),
            branchId,
            claims.get("role", String.class)
        );
    }
}
