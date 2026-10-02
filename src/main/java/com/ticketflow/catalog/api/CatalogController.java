package com.ticketflow.catalog.api;

import com.ticketflow.catalog.application.CatalogService;
import com.ticketflow.catalog.domain.SalesWindow;
import com.ticketflow.shared.api.Ids;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.time.Instant;
import java.util.List;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

@RestController
@Profile("infrastructure")
@RequestMapping("/api/v1")
public class CatalogController {
    private final CatalogService catalog;
    public CatalogController(CatalogService catalog) { this.catalog = catalog; }
    public record EventInput(@NotBlank @Size(max=120) String name, @NotNull @Size(max=4000) String description, @NotBlank @Size(max=40) String category, @Size(max=2048) String posterUrl) { }
    public record SessionInput(@NotBlank String venueId, @NotNull Instant startTime, @NotNull Instant salesStartTime, @NotNull Instant salesEndTime, @NotBlank @Size(max=64) String timezone) { }
    @PostMapping("/admin/events") @ResponseStatus(HttpStatus.CREATED)
    CatalogService.Event create(@Valid @RequestBody EventInput input) { return catalog.createEvent(input.name(),input.description(),input.category(),input.posterUrl()); }
    @GetMapping("/admin/events") List<CatalogService.Event> adminEvents(@RequestParam(defaultValue="0") int page, @RequestParam(defaultValue="20") int size) { return catalog.events(page,size,true); }
    @GetMapping("/admin/events/{id}") CatalogService.Event adminEvent(@PathVariable String id) { return catalog.event(Ids.parse(id),true); }
    @GetMapping("/events") List<CatalogService.Event> events(@RequestParam(defaultValue="0") int page, @RequestParam(defaultValue="20") int size) { return catalog.events(page,size,false); }
    @GetMapping("/events/{id}") CatalogService.Event event(@PathVariable String id) { return catalog.event(Ids.parse(id),false); }
    @PostMapping("/admin/events/{id}/sessions") @ResponseStatus(HttpStatus.CREATED)
    CatalogService.Session createSession(@PathVariable String id, @Valid @RequestBody SessionInput input) {
        return catalog.createSession(Ids.parse(id),Ids.parse(input.venueId()),new SalesWindow(input.startTime(),input.salesStartTime(),input.salesEndTime(),input.timezone()));
    }
    @GetMapping("/admin/events/{id}/sessions") List<CatalogService.Session> adminSessions(@PathVariable String id) { return catalog.sessions(Ids.parse(id),true); }
    @GetMapping("/admin/sessions/{id}") CatalogService.Session adminSession(@PathVariable String id) { return catalog.session(Ids.parse(id)); }
    @GetMapping("/events/{id}/sessions") List<CatalogService.Session> sessions(@PathVariable String id) { return catalog.sessions(Ids.parse(id),false); }
}
