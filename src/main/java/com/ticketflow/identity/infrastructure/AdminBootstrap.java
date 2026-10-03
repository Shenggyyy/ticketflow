package com.ticketflow.identity.infrastructure;

import com.ticketflow.identity.application.AccountService;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.annotation.*;

@Configuration(proxyBeanMethods = false)
@Profile("local")
public class AdminBootstrap {
    @Bean ApplicationRunner localAdmin(SecurityProperties properties, AccountService accounts) {
        return args -> {
            if (properties.adminBootstrapEnabled()) accounts.bootstrapAdmin(properties.adminEmail(), properties.adminPassword());
        };
    }
}
