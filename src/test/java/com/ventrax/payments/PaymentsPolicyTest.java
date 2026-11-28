package com.ventrax.payments;

import static org.junit.jupiter.api.Assertions.*;

import com.ventrax.payments.domain.PaymentsPolicy;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;

class PaymentsPolicyTest {
    @Test
    void endOfMonthUsesCalendar() {
        assertEquals(
                Instant.parse("2026-02-28T15:00:00Z"),
                PaymentsPolicy.monthEnd(Instant.parse("2026-01-31T15:00:00Z")));
    }

    @Test
    void paidEndIsExclusive() {
        var a = Instant.parse("2026-01-01T00:00:00Z");
        var b = PaymentsPolicy.monthEnd(a);
        assertTrue(PaymentsPolicy.covers(a, b, a));
        assertFalse(PaymentsPolicy.covers(a, b, b));
    }

    @Test
    void rejectsNegativeMoney() {
        assertThrows(
                IllegalArgumentException.class, () -> PaymentsPolicy.money(new BigDecimal("-1")));
    }

    @Test
    void rejectsFractionalCent() {
        assertThrows(
                IllegalArgumentException.class, () -> PaymentsPolicy.money(new BigDecimal("1.001")));
    }
}
