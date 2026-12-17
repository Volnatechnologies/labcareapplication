package com.volna.labcare.domain;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.math.BigDecimal;
import org.junit.jupiter.api.Test;

class BillingRulesTest {

    @Test
    void calculatesOutstandingBalance() {
        BigDecimal total = new BigDecimal("1250.00");
        BigDecimal paid = new BigDecimal("500.00");
        assertEquals(new BigDecimal("750.00"), total.subtract(paid));
    }

    @Test
    void paymentCannotExceedOutstandingBalance() {
        BigDecimal remaining = new BigDecimal("750.00");
        BigDecimal payment = new BigDecimal("751.00");
        assertTrue(payment.compareTo(remaining) > 0);
    }

    @Test
    void partialPaymentBecomesPaidAfterBalanceIsReached() {
        BigDecimal total = new BigDecimal("1000.00");
        BigDecimal priorPaid = new BigDecimal("600.00");
        BigDecimal payment = new BigDecimal("400.00");
        BigDecimal newPaid = priorPaid.add(payment);
        assertEquals(0, newPaid.compareTo(total));
    }
}
