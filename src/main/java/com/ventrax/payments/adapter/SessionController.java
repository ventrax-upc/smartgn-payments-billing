package com.ventrax.payments.adapter;

import com.ventrax.payments.application.*;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpStatus;

import java.math.BigDecimal;
import org.springframework.web.bind.annotation.*;

import java.util.*;

@RestController
@Profile("local | sandbox")
public class SessionController {
    private static final String LOCAL_CHECKOUT_ACTION = "SMARTGN_LOCAL_CHECKOUT";
    private final PaymentsService service;

    private final NiubizSandbox sandbox;
    private final Optional<LocalPaymentGateway> localGateway;
    private final boolean browserSimulationEnabled;

    public SessionController(
            PaymentsService service, NiubizSandbox sandbox, Optional<LocalPaymentGateway> localGateway,
            @Value("${LOCAL_BROWSER_CHECKOUT_ENABLED:false}") boolean browserSimulationEnabled) {
        this.service = service;
        this.sandbox = sandbox;
        this.localGateway = localGateway;
        if (localGateway.isEmpty() && browserSimulationEnabled) {
            throw new IllegalStateException("Browser payment simulation requires the local profile");
        }
        this.browserSimulationEnabled = browserSimulationEnabled;
    }

    @PostMapping("/api/v1/checkout/orders/{id}/sessions")
    public Object session(
            @PathVariable UUID id, @RequestHeader("X-Checkout-Secret") String secret) {
        var order = service.safeOrder(id, secret, null);
        if (sandbox.enabled()) return sandbox.session(id, order);
        if (localGateway.isEmpty()) {
            throw PaymentsService.error(HttpStatus.SERVICE_UNAVAILABLE, "Niubiz sandbox is disabled");
        }
        return Map.of(
                "orderId",
                id,
                "testMode",
                true,
                "provider",
                "LOCAL_TEST_DOUBLE",
                "localCheckoutAction", browserSimulationEnabled ? LOCAL_CHECKOUT_ACTION : "");
    }

    public record Authorization(
            @jakarta.validation.constraints.NotBlank
            @jakarta.validation.constraints.Pattern(regexp = "[A-Za-z0-9_-]{16,200}") String transactionToken) {}

    @GetMapping("/api/v1/subscriptions/pro/sandbox")
    public Map<String, Boolean> sandboxCapability() {
        return Map.of("enabled", sandbox.enabled(), "cardEnrollmentEnabled", sandbox.cardEnrollmentEnabled());
    }

    @PostMapping("/api/v1/subscriptions/pro/sandbox")
    public Object startProSandbox(@RequestAttribute("actor") IdentityPort.Account actor) {
        requireSandbox();
        return service.sandboxProOrder(actor, sandbox.cardEnrollmentEnabled());
    }

    @GetMapping("/api/v1/subscriptions/pro/sandbox/{id}")
    public Object proSandboxStatus(@RequestAttribute("actor") IdentityPort.Account actor, @PathVariable UUID id) {
        requireSandbox();
        return service.sandboxProOrder(id, actor);
    }

    @PostMapping("/api/v1/subscriptions/pro/sandbox/{id}/session")
    public Object proSandboxSession(@RequestAttribute("actor") IdentityPort.Account actor, @PathVariable UUID id) {
        requireSandbox();
        return sandbox.session(id, service.sandboxProOrder(id, actor));
    }

    @PostMapping("/api/v1/subscriptions/pro/sandbox/{id}/authorize")
    public Object proSandboxAuthorize(@RequestAttribute("actor") IdentityPort.Account actor, @PathVariable UUID id,
            @jakarta.validation.Valid @RequestBody Authorization body) {
        requireSandbox();
        return sandbox.authorize(id, service.sandboxProOrder(id, actor), body.transactionToken(), service);
    }

    @PostMapping("/api/v1/payment-methods/sandbox/session")
    public Object cardSandboxSession(@RequestAttribute("actor") IdentityPort.Account actor) {
        requireCardEnrollment();
        return sandbox.cardSession(service.principal(actor), actor.email());
    }

    @PostMapping("/api/v1/payment-methods/sandbox/{id}/register")
    public Object registerSandboxCard(@RequestAttribute("actor") IdentityPort.Account actor, @PathVariable UUID id,
            @jakarta.validation.Valid @RequestBody Authorization body) {
        requireCardEnrollment();
        return sandbox.registerCard(service.principal(actor), id, body.transactionToken());
    }

    public record SimulatedCard(
            @jakarta.validation.constraints.NotNull
            @jakarta.validation.constraints.Pattern(regexp = "[0-9]{4}") String lastFour,
            boolean approvedFixture) {}

    public record SimulatedPayment(@jakarta.validation.constraints.NotNull UUID paymentMethodId) {}

    @PostMapping("/api/v1/payment-methods/sandbox/simulated")
    public Object saveSimulatedCard(@RequestAttribute("actor") IdentityPort.Account actor,
            @jakarta.validation.Valid @RequestBody SimulatedCard body) {
        requireSimulatedCards();
        return sandbox.saveSimulatedCard(service.principal(actor), body.lastFour(), body.approvedFixture());
    }

    @PostMapping("/api/v1/subscriptions/pro/sandbox/simulated")
    public Object paySimulatedPro(@RequestAttribute("actor") IdentityPort.Account actor,
            @jakarta.validation.Valid @RequestBody SimulatedPayment body) {
        requireSimulatedCards();
        return service.paySimulatedPro(actor, body.paymentMethodId());
    }

    private void requireSimulatedCards() {
        requireSandbox();
        if (sandbox.cardEnrollmentEnabled())
            throw PaymentsService.error(HttpStatus.CONFLICT, "Use the provider card registration");
    }

    private void requireCardEnrollment() {
        if (!sandbox.cardEnrollmentEnabled())
            throw PaymentsService.error(HttpStatus.SERVICE_UNAVAILABLE, "The Niubiz Sandbox merchant does not support saving cards");
    }

    private void requireSandbox() {
        if (!sandbox.enabled())
            throw PaymentsService.error(HttpStatus.SERVICE_UNAVAILABLE, "Niubiz sandbox is disabled");
    }

    @PostMapping("/api/v1/checkout/orders/{id}/sandbox-authorizations")
    public Object authorize(@PathVariable UUID id, @RequestHeader("X-Checkout-Secret") String secret,
            @jakarta.validation.Valid @RequestBody Authorization body) {
        var order = service.safeOrder(id, secret, null);
        if (sandbox.enabled() || localGateway.isEmpty() || !browserSimulationEnabled
                || !LOCAL_CHECKOUT_ACTION.equals(body.transactionToken())) {
            return sandbox.authorize(id, order, body.transactionToken(), service);
        }
        if (!"INITIAL".equals(order.get("reason"))) {
            throw PaymentsService.error(HttpStatus.CONFLICT, "Only initial purchases use the local checkout");
        }
        if ("CONFIRMED".equals(order.get("status"))) {
            return order;
        }
        if (!"PENDING".equals(order.get("status"))) {
            throw PaymentsService.error(HttpStatus.CONFLICT, "The local checkout order is not pending");
        }
        String reference = "local-browser-" + id;
        localGateway.orElseThrow().fixture(reference, id, "CONFIRMED", (BigDecimal) order.get("amount"));
        return service.confirm(id, reference);
    }
}
