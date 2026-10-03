package com.ticketflow.ticket.api;

import com.ticketflow.ticket.application.*;
import com.ticketflow.shared.api.Ids;
import java.util.List;
import org.springframework.context.annotation.Profile;
import org.springframework.http.MediaType;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;

@RestController
@Profile("infrastructure")
@RequestMapping("/api/v1")
public class TicketController {
    private final TicketService tickets;
    public TicketController(TicketService tickets) { this.tickets=tickets; }
    @GetMapping("/me/tickets") List<TicketService.TicketView> list(@AuthenticationPrincipal Jwt jwt,@RequestParam(defaultValue="0") int page,@RequestParam(defaultValue="20") int size) { return tickets.list(Ids.parse(jwt.getSubject()),page,size); }
    @GetMapping("/tickets/{id}") TicketService.Detail read(@AuthenticationPrincipal Jwt jwt,@PathVariable String id) { return tickets.read(Ids.parse(jwt.getSubject()),Ids.parse(id)); }
    @GetMapping(value="/tickets/{id}/qr",produces=MediaType.IMAGE_PNG_VALUE) byte[] qr(@AuthenticationPrincipal Jwt jwt,@PathVariable String id) { return TicketQr.png(tickets.read(Ids.parse(jwt.getSubject()),Ids.parse(id)).ticketCode()); }
}
