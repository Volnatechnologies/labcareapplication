package com.volna.labcare.security;

import java.util.UUID;

public record LabCarePrincipal(UUID userId, UUID tenantId, UUID branchId, String role) {
}
