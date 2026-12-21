package com.volna.labcare.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.UUID;
import org.junit.jupiter.api.Test;

class JwtServiceTest {

    private final JwtService service = new JwtService(
        "test-secret-that-is-at-least-sixty-four-characters-long-for-hmac-security",
        30,
        "test"
    );

    @Test
    void roundTripsTenantPrincipal() {
        LabCarePrincipal principal = new LabCarePrincipal(
            UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), "Laboratory Owner"
        );

        LabCarePrincipal parsed = service.parse(service.createToken(principal));

        assertEquals(principal, parsed);
    }

    @Test
    void rejectsTamperedToken() {
        String token = service.createToken(new LabCarePrincipal(
            UUID.randomUUID(), UUID.randomUUID(), null, "Receptionist"
        ));
        assertThrows(RuntimeException.class, () -> service.parse(token + "tampered"));
    }
}
