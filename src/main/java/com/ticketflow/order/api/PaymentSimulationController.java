package com.ticketflow.order.api;

import com.ticketflow.order.application.CheckoutService;
import com.ticketflow.payment.application.*;
import com.ticketflow.shared.api.Ids;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Profile;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;

@RestController
@Profile("infrastructure")
@ConditionalOnProperty(name="ticketflow.payment.simulator-enabled",havingValue="true")
@RequestMapping("/api/v1/payments")
public class PaymentSimulationController {
    private final CheckoutService checkout;
    public PaymentSimulationController(CheckoutService checkout) { this.checkout=checkout; }
    public record EmptyInput() { }
    @PostMapping("/{orderId}/confirm") PaymentAttempts.Attempt confirm(@AuthenticationPrincipal Jwt jwt,@PathVariable String orderId,@RequestHeader("Idempotency-Key") String key,@RequestBody(required=false) EmptyInput input) {
        return checkout.simulate(Ids.parse(jwt.getSubject()),Ids.parse(orderId),key,PaymentGateway.Outcome.SUCCEEDED);
    }
    @PostMapping("/{orderId}/fail") PaymentAttempts.Attempt fail(@AuthenticationPrincipal Jwt jwt,@PathVariable String orderId,@RequestHeader("Idempotency-Key") String key,@RequestBody(required=false) EmptyInput input) {
        return checkout.simulate(Ids.parse(jwt.getSubject()),Ids.parse(orderId),key,PaymentGateway.Outcome.FAILED);
    }
}
