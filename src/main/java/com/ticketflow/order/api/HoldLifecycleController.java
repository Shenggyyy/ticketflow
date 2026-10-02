package com.ticketflow.order.api;

import com.ticketflow.order.application.HoldLifecycleService;
import com.ticketflow.shared.api.Ids;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;

@RestController
@Profile("infrastructure")
public class HoldLifecycleController {
    private final HoldLifecycleService lifecycle;
    public HoldLifecycleController(HoldLifecycleService lifecycle) { this.lifecycle=lifecycle; }
    @DeleteMapping("/api/v1/holds/{id}") @ResponseStatus(HttpStatus.NO_CONTENT)
    void cancel(@AuthenticationPrincipal Jwt jwt,@PathVariable String id) { lifecycle.cancel(Ids.parse(jwt.getSubject()),Ids.parse(id)); }
}
