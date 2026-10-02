package com.ticketflow.order.application;

import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.*;
import org.springframework.scheduling.annotation.*;

@Configuration(proxyBeanMethods=false)
@Profile("infrastructure")
@EnableScheduling
@ConditionalOnProperty(name="ticketflow.reservation.cleanup-enabled",havingValue="true",matchIfMissing=true)
public class HoldExpirationScheduler {
    private final HoldLifecycleService lifecycle;
    public HoldExpirationScheduler(HoldLifecycleService lifecycle) { this.lifecycle=lifecycle; }
    @Scheduled(fixedDelayString="${ticketflow.reservation.cleanup-delay-ms:15000}")
    void expire() {
        try { lifecycle.sweep(); }
        catch(RuntimeException failure) { LoggerFactory.getLogger(HoldExpirationScheduler.class).warn("Hold cleanup failed ({})",failure.getClass().getSimpleName()); }
    }
}
