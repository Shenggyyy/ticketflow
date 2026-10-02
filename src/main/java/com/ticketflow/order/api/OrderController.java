package com.ticketflow.order.api;

import com.ticketflow.order.application.OrderService;
import com.ticketflow.shared.api.Ids;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import java.util.List;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;

@RestController
@Profile("infrastructure")
@RequestMapping("/api/v1")
public class OrderController {
    private final OrderService orders;
    public OrderController(OrderService orders) { this.orders=orders; }
    public record OrderInput(@NotBlank String holdId) { }
    @PostMapping("/orders") @ResponseStatus(HttpStatus.CREATED)
    OrderService.OrderView create(@AuthenticationPrincipal Jwt jwt,@Valid @RequestBody OrderInput input) { return orders.create(Ids.parse(jwt.getSubject()),Ids.parse(input.holdId())); }
    @GetMapping("/orders/{id}") OrderService.OrderView read(@AuthenticationPrincipal Jwt jwt,@PathVariable String id) { return orders.read(Ids.parse(jwt.getSubject()),Ids.parse(id)); }
    @GetMapping("/me/orders") List<OrderService.OrderView> list(@AuthenticationPrincipal Jwt jwt,@RequestParam(defaultValue="0") int page,@RequestParam(defaultValue="20") int size) { return orders.list(Ids.parse(jwt.getSubject()),page,size); }
}
