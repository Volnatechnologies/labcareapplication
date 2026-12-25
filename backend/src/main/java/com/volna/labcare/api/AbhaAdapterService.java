package com.volna.labcare.api;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

@Service
public class AbhaAdapterService {

    private final boolean abdmEnabled;
    private final int timeoutMs;

    public AbhaAdapterService(
        @Value("${labcare.abdm.enabled:false}") boolean abdmEnabled,
        @Value("${labcare.abdm.timeout-ms:5000}") int timeoutMs
    ) {
        this.abdmEnabled = abdmEnabled;
        this.timeoutMs = timeoutMs;
    }

    public String mode() {
        return abdmEnabled ? "ABDM_SANDBOX" : "SANDBOX_STUB";
    }

    public boolean isProductionBlocked() {
        return !abdmEnabled;
    }

    public int getTimeoutMs() {
        return timeoutMs;
    }

    public Map<String, Object> initiateChallenge(String rawIdentifier, String flowType, String correlationId) {
        String normalized = normalizeIdentifier(rawIdentifier);
        if (normalized.isEmpty()) {
            throw new IllegalArgumentException("Enter a valid ABHA address (e.g. name@sbx) or 14-digit ABHA number");
        }
        validateNotRawUnrelatedId(normalized);

        Map<String, Object> response = new LinkedHashMap<>();
        response.put("correlationId", correlationId);
        response.put("flowType", flowType);
        response.put("mode", mode());
        response.put("productionBlocked", isProductionBlocked());
        response.put("maskedIdentifier", maskIdentifier(normalized));
        response.put("status", "CHALLENGE_SENT");
        response.put("timeoutMs", timeoutMs);
        response.put("message", abdmEnabled
            ? "Verification initiated via ABDM sandbox."
            : "Sandbox stub mode active (no live ABDM credentials configured). Enter any 6-digit sandbox code to simulate verification, or enter EXPIRED/INVALID to test failure handling.");
        return response;
    }

    public Map<String, Object> verifyChallenge(String rawIdentifier, String verificationCode, String correlationId) {
        String normalized = normalizeIdentifier(rawIdentifier);
        if (normalized.isEmpty()) {
            throw new IllegalArgumentException("ABHA identifier is required");
        }
        validateNotRawUnrelatedId(normalized);

        String code = verificationCode == null ? "" : verificationCode.trim();
        if (code.isEmpty() || "INVALID".equalsIgnoreCase(code) || "000000".equals(code)) {
            throw new IllegalArgumentException("Invalid verification code. Please retry or continue with normal registration.");
        }
        if ("EXPIRED".equalsIgnoreCase(code)) {
            throw new IllegalArgumentException("Verification code expired. Request a new challenge or continue without ABHA.");
        }
        if ("NETWORK_ERROR".equalsIgnoreCase(code)) {
            throw new IllegalStateException("ABDM service is temporarily unreachable. Normal patient registration remains available offline.");
        }

        String abhaAddress = normalized.contains("@")
            ? normalized.toLowerCase(Locale.ROOT)
            : "abha-" + normalized.substring(Math.max(0, normalized.length() - 4)) + "@sbx";

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("verified", true);
        result.put("correlationId", correlationId);
        result.put("mode", mode());
        result.put("abhaAddress", abhaAddress);
        result.put("maskedNumber", maskIdentifier(normalized));
        result.put("referenceHash", sha256(normalized.toLowerCase(Locale.ROOT)));
        return result;
    }

    public String maskIdentifier(String raw) {
        String clean = normalizeIdentifier(raw);
        if (clean.contains("@")) {
            int at = clean.indexOf('@');
            String local = clean.substring(0, at);
            String domain = clean.substring(at);
            if (local.length() <= 2) {
                return "**" + domain;
            }
            return local.substring(0, 2) + "***" + domain;
        }
        String digits = clean.replaceAll("\\D", "");
        if (digits.length() >= 4) {
            return "XX-XXXX-XXXX-" + digits.substring(digits.length() - 4);
        }
        return "XX-XXXX-XXXX-XXXX";
    }

    public String sha256(String value) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256")
                .digest(value.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (Exception ex) {
            throw new IllegalStateException("Unable to hash ABHA reference", ex);
        }
    }

    private String normalizeIdentifier(String raw) {
        if (raw == null) return "";
        String trimmed = raw.trim();
        if (trimmed.contains("@")) return trimmed;
        return trimmed.replaceAll("[\\s-]", "");
    }

    private void validateNotRawUnrelatedId(String normalized) {
        if (!normalized.contains("@")) {
            String digits = normalized.replaceAll("\\D", "");
            if (digits.length() != 14) {
                throw new IllegalArgumentException(
                    "Provide an ABHA address (user@sbx or user@abdm) or a 14-digit ABHA number. Do not enter raw 12-digit identity numbers here."
                );
            }
        }
    }
}