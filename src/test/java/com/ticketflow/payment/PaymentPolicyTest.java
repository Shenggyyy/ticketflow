package com.ticketflow.payment;

import com.ticketflow.payment.application.*;
import com.ticketflow.shared.api.ApiException;
import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;
import static org.assertj.core.api.Assertions.*;

class PaymentPolicyTest {
    @Test void productionDefaultsOffAndCannotEnableSimulatorEvenWithMixedProfiles() {
        var env=new MockEnvironment(); env.setActiveProfiles("production");
        assertThatThrownBy(()->new PaymentSimulationPolicy(false,env).requireEnabled()).isInstanceOf(ApiException.class);
        assertThatThrownBy(()->new PaymentSimulationPolicy(true,env)).isInstanceOf(IllegalStateException.class);
        env.setActiveProfiles("production","local"); assertThatThrownBy(()->new PaymentSimulationPolicy(true,env)).isInstanceOf(IllegalStateException.class);
        env.setActiveProfiles("infrastructure"); assertThatThrownBy(()->new PaymentSimulationPolicy(true,env)).isInstanceOf(IllegalStateException.class);
        env.setActiveProfiles("local"); assertThat(new PaymentSimulationPolicy(true,env).simulate(100,"CNY",PaymentGateway.Outcome.FAILED)).isEqualTo(PaymentGateway.Outcome.FAILED);
    }
}
