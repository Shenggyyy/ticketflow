package com.ticketflow.reservation.api;

import com.ticketflow.reservation.application.HoldService;
import com.ticketflow.shared.api.Ids;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.util.List;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;

@RestController
@Profile("infrastructure")
@RequestMapping("/api/v1/holds")
public class HoldController {
    private final HoldService holds;
    public HoldController(HoldService holds) { this.holds=holds; }
    public record HoldInput(@NotBlank String sessionId,@NotEmpty @Size(max=4) List<@NotBlank String> seatIds) { }
    @PostMapping @ResponseStatus(HttpStatus.CREATED)
    HoldService.HoldView create(@AuthenticationPrincipal Jwt jwt,@RequestHeader("Idempotency-Key") String key,@Valid @RequestBody HoldInput input) {
        return holds.create(Ids.parse(jwt.getSubject()),Ids.parse(input.sessionId()),input.seatIds().stream().map(Ids::parse).toList(),key);
    }
    @GetMapping("/{id}") HoldService.HoldView read(@AuthenticationPrincipal Jwt jwt,@PathVariable String id) { return holds.read(Ids.parse(jwt.getSubject()),Ids.parse(id)); }
}
