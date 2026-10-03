package com.ticketflow.catalog.api;

import com.ticketflow.catalog.application.PricingService;
import com.ticketflow.catalog.domain.Money;
import com.ticketflow.shared.api.Ids;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.util.List;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

@RestController
@Profile("infrastructure")
@RequestMapping("/api/v1/admin/sessions/{id}/price-tiers")
public class PricingController {
    private final PricingService prices;
    public PricingController(PricingService prices) { this.prices=prices; }
    public record PriceInput(@NotBlank @Size(max=80) String name,@NotNull @Min(0) @Max(2305843009213693951L) Long amountMinor,
            @NotBlank String currency,@NotEmpty @Size(max=100) List<@NotBlank String> sectionIds) { }
    @PostMapping @ResponseStatus(HttpStatus.CREATED)
    PricingService.Price create(@PathVariable String id,@Valid @RequestBody PriceInput input) {
        return prices.create(Ids.parse(id),input.name(),new Money(input.amountMinor(),input.currency()),input.sectionIds().stream().map(Ids::parse).toList());
    }
    @GetMapping List<PricingService.Price> list(@PathVariable String id) { return prices.list(Ids.parse(id)); }
}
