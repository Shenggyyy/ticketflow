package com.ticketflow.catalog.api;

import com.ticketflow.catalog.application.*;
import com.ticketflow.reservation.application.InventoryPublication;
import com.ticketflow.shared.api.Ids;
import java.util.List;
import org.springframework.context.annotation.Profile;
import org.springframework.web.bind.annotation.*;

@RestController
@Profile("infrastructure")
@RequestMapping("/api/v1")
public class PublicationController {
    private final SessionPublisher publisher;
    public PublicationController(SessionPublisher publisher) { this.publisher=publisher; }
    @PostMapping("/admin/sessions/{id}/publish") CatalogService.Session publish(@PathVariable String id) { return publisher.publish(Ids.parse(id)); }
    @GetMapping("/sessions/{id}/seats") List<InventoryPublication.SeatView> seats(@PathVariable String id) { return publisher.seats(Ids.parse(id)); }
}
