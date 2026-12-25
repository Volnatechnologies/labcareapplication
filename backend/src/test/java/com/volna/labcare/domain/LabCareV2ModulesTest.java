package com.volna.labcare.domain;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.volna.labcare.api.AbhaAdapterService;
import com.volna.labcare.api.SubscriptionController;
import com.volna.labcare.api.TemplateController;
import java.sql.Timestamp;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.util.Map;
import org.junit.jupiter.api.Test;

class LabCareV2ModulesTest {

    @Test
    void subscriptionExpiryUsesCalendarYearsAndNullForLifetime() {
        ZonedDateTime start = ZonedDateTime.of(2026, 12, 24, 10, 0, 0, 0, ZoneOffset.UTC);

        Timestamp yearly = SubscriptionController.calculateExpiry("YEARLY", 12, start);
        Timestamp threeYear = SubscriptionController.calculateExpiry("THREE_YEAR", 36, start);
        Timestamp lifetime = SubscriptionController.calculateExpiry("LIFETIME", null, start);

        assertNotNull(yearly);
        assertEquals(start.plusYears(1).toInstant(), yearly.toInstant());
        assertNotNull(threeYear);
        assertEquals(start.plusYears(3).toInstant(), threeYear.toInstant());
        assertNull(lifetime);
    }

    @Test
    void builtInReportThemesExposeAllFourA4Layouts() {
        Map<String, Object> classic = TemplateController.builtInConfiguration("classic_clinical");
        Map<String, Object> teal = TemplateController.builtInConfiguration("modern_teal");
        Map<String, Object> mono = TemplateController.builtInConfiguration("minimal_monochrome");
        Map<String, Object> blue = TemplateController.builtInConfiguration("diagnostic_blue");

        assertEquals("A4", classic.get("pageSize"));
        assertEquals("A4", teal.get("pageSize"));
        assertEquals("A4", mono.get("pageSize"));
        assertEquals("A4", blue.get("pageSize"));

        Map<?, ?> classicStyle = (Map<?, ?>) classic.get("style");
        Map<?, ?> tealStyle = (Map<?, ?>) teal.get("style");
        Map<?, ?> monoStyle = (Map<?, ?>) mono.get("style");
        Map<?, ?> blueStyle = (Map<?, ?>) blue.get("style");

        assertEquals("Times", classicStyle.get("fontFamily"));
        assertEquals("#167B75", tealStyle.get("accentColor"));
        assertEquals("#111827", monoStyle.get("accentColor"));
        assertEquals("#1D4ED8", blueStyle.get("accentColor"));
    }

    @Test
    void abhaStubMasksIdentifiersAndHandlesFailureModes() {
        AbhaAdapterService adapter = new AbhaAdapterService(false, 5000);

        assertEquals("SANDBOX_STUB", adapter.mode());
        assertTrue(adapter.isProductionBlocked());
        assertEquals("ra***@sbx", adapter.maskIdentifier("ramesh.kumar@sbx"));
        assertEquals("XX-XXXX-XXXX-9012", adapter.maskIdentifier("91-1234-5678-9012"));

        Map<String, Object> challenge = adapter.initiateChallenge("ramesh@sbx", "ABHA_DISCOVERY", "CORR-1");
        assertEquals("CHALLENGE_SENT", challenge.get("status"));

        Map<String, Object> verified = adapter.verifyChallenge("ramesh@sbx", "123456", "CORR-1");
        assertEquals(true, verified.get("verified"));
        assertEquals("ramesh@sbx", verified.get("abhaAddress"));
        assertNotNull(verified.get("referenceHash"));

        assertThrows(IllegalArgumentException.class, () -> adapter.initiateChallenge("12345", "ABHA_NUMBER_OTP", "CORR-2"));
        assertThrows(IllegalArgumentException.class, () -> adapter.verifyChallenge("ramesh@sbx", "INVALID", "CORR-3"));
        assertThrows(IllegalArgumentException.class, () -> adapter.verifyChallenge("ramesh@sbx", "EXPIRED", "CORR-4"));
        assertThrows(IllegalStateException.class, () -> adapter.verifyChallenge("ramesh@sbx", "NETWORK_ERROR", "CORR-5"));
    }
}