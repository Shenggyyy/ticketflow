package com.ticketflow.payment.application;

import com.ticketflow.shared.api.ApiException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Profile;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;
import org.springframework.stereotype.Component;

@Component
@Profile("infrastructure")
public class PaymentSimulationPolicy implements PaymentGateway {
    private final boolean enabled;
    public PaymentSimulationPolicy(@Value("${ticketflow.payment.simulator-enabled:false}") boolean enabled,Environment environment) {
        if(enabled && (environment.acceptsProfiles(Profiles.of("production")) || !environment.acceptsProfiles(Profiles.of("local","demo","test"))))
            throw new IllegalStateException("Payment simulator is restricted to local/demo/test profiles");
        this.enabled=enabled;
    }
    public void requireEnabled() { if(!enabled) throw ApiException.hidden(); }
    @Override public Outcome simulate(long amountMinor,String currency,Outcome requested) {
        requireEnabled();
        if(amountMinor<0 || !"CNY".equals(currency) || requested==null) throw ApiException.invalid("Invalid simulated payment");
        return requested;
    }
}
