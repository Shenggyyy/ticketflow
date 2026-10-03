package com.ticketflow.catalog.api;

import com.ticketflow.shared.api.Ids;
import com.ticketflow.catalog.application.*;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.math.BigDecimal;
import java.util.List;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

@RestController
@Profile("infrastructure")
@RequestMapping("/api/v1/admin")
public class VenueController {
    private final VenueService venues;
    public VenueController(VenueService venues) { this.venues = venues; }
    public record VenueInput(@NotBlank @Size(max=120) String name, @NotBlank @Size(max=255) String address, @NotBlank @Size(max=64) String timezone) { }
    public record SectionInput(@NotBlank @Size(max=80) String name, @Min(0) @Max(10000) int displayOrder) { }
    public record SeatInput(@NotBlank @Size(max=16) String rowLabel, @NotBlank @Size(max=16) String seatNumber,
            @Min(1) @Max(10000) int positionInRow, @NotBlank @Size(max=40) String blockKey,
            @NotNull @DecimalMin("0") @DecimalMax("10000") @Digits(integer=5, fraction=3) BigDecimal xCoordinate,
            @NotNull @DecimalMin("0") @DecimalMax("10000") @Digits(integer=5, fraction=3) BigDecimal yCoordinate, @NotNull Boolean enabled) { }
    public record SeatBatch(@NotEmpty @Size(max=100) List<@NotNull @Valid SeatInput> seats) { }
    @PostMapping("/venues") @ResponseStatus(HttpStatus.CREATED)
    VenueCatalog.Venue create(@Valid @RequestBody VenueInput input) { return venues.createVenue(input.name(), input.address(), input.timezone()); }
    @GetMapping("/venues") List<VenueCatalog.Venue> list(@RequestParam(defaultValue="0") int page, @RequestParam(defaultValue="20") int size) { return venues.list(page, size); }
    @GetMapping("/venues/{id}") VenueCatalog.Venue get(@PathVariable String id) { return venues.requireVenue(Ids.parse(id)); }
    @PostMapping("/venues/{id}/sections") @ResponseStatus(HttpStatus.CREATED)
    VenueCatalog.Section section(@PathVariable String id, @Valid @RequestBody SectionInput input) { return venues.createSection(Ids.parse(id), input.name(), input.displayOrder()); }
    @GetMapping("/venues/{id}/sections") List<VenueCatalog.Section> sections(@PathVariable String id) { return venues.sections(Ids.parse(id)); }
    @PostMapping("/sections/{id}/seats") @ResponseStatus(HttpStatus.CREATED)
    List<VenueCatalog.PhysicalSeat> seats(@PathVariable String id, @Valid @RequestBody SeatBatch input) {
        return venues.addSeats(Ids.parse(id), input.seats().stream().map(s -> new VenueService.SeatInput(s.rowLabel(), s.seatNumber(), s.positionInRow(), s.blockKey(), s.xCoordinate(), s.yCoordinate(), s.enabled())).toList());
    }
    @GetMapping("/venues/{id}/layout") VenueCatalog.Layout layout(@PathVariable String id) { return venues.layout(Ids.parse(id)); }
}
