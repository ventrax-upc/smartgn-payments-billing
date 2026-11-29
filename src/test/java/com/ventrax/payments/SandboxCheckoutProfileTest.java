package com.ventrax.payments;

import com.ventrax.payments.adapter.LocalFixtureController;
import com.ventrax.payments.adapter.LocalPaymentGateway;
import com.ventrax.payments.adapter.NiubizSandbox;
import com.ventrax.payments.adapter.SessionController;
import com.ventrax.payments.application.PaymentsService;
import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class SandboxCheckoutProfileTest {
    @Test
    void hostedSandboxExposesCheckoutWithoutLocalFixtures() {
        var payments = mock(PaymentsService.class);
        var sandbox = mock(NiubizSandbox.class);
        try (var context = new AnnotationConfigApplicationContext()) {
            context.getEnvironment().setActiveProfiles("sandbox");
            context.registerBean(PaymentsService.class, () -> payments);
            context.registerBean(NiubizSandbox.class, () -> sandbox);
            context.register(SessionController.class, LocalFixtureController.class, LocalPaymentGateway.class);
            context.refresh();

            assertTrue(context.getBeansOfType(LocalFixtureController.class).isEmpty());
            assertTrue(context.getBeansOfType(LocalPaymentGateway.class).isEmpty());
            var checkout = context.getBean(SessionController.class);
            var orderId = UUID.randomUUID();
            Map<String, Object> order = Map.of("reason", "INITIAL", "status", "PENDING");
            when(payments.safeOrder(orderId, "secret", null)).thenReturn(order);

            var disabled = assertThrows(ResponseStatusException.class,
                    () -> checkout.session(orderId, "secret"));
            assertEquals(HttpStatus.SERVICE_UNAVAILABLE, disabled.getStatusCode());
            verify(sandbox, never()).session(orderId, order);

            when(sandbox.enabled()).thenReturn(true);
            when(sandbox.session(orderId, order)).thenReturn(Map.of("provider", "NIUBIZ_SANDBOX"));
            assertEquals(Map.of("provider", "NIUBIZ_SANDBOX"), checkout.session(orderId, "secret"));
        }
    }

    @Test
    void hostedSandboxRejectsBrowserSimulation() {
        assertThrows(IllegalStateException.class, () -> new SessionController(
                mock(PaymentsService.class), mock(NiubizSandbox.class), Optional.empty(), true));
    }
}
