package com.ourcar.sales.order.infrastructure.web;

import com.ourcar.sales.order.core.exception.BuyerIdentityException;
import com.ourcar.sales.order.infrastructure.web.dto.CreateOrderRequest;
import com.ourcar.sales.order.infrastructure.web.dto.OrderResponse;
import com.ourcar.sales.order.interfaceadapter.controller.OrderController;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.bind.annotation.*;

import java.net.URI;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/orders")
public class OrderRestController {
    private final OrderController orders;

    public OrderRestController(OrderController orders) {
        this.orders = orders;
    }

    @PostMapping
    public ResponseEntity<OrderResponse> create(@RequestHeader("Idempotency-Key") String key,
                                                @Valid @RequestBody CreateOrderRequest request,
                                                JwtAuthenticationToken authentication) {
        var token = authentication.getToken();
        if (!Boolean.TRUE.equals(token.getClaims().get("email_verified"))
                || !(token.getClaims().get("email") instanceof String email)) {
            throw new BuyerIdentityException();
        }
        var order = OrderResponse.from(orders.create(token.getSubject(), email, key, request.vehicleUnitId()));
        return ResponseEntity.created(URI.create("/api/v1/orders/" + order.id())).body(order);
    }

    @GetMapping("/{id}")
    public OrderResponse get(@PathVariable UUID id, JwtAuthenticationToken authentication) {
        return OrderResponse.from(orders.get(id, authentication.getToken().getSubject(), isAdmin(authentication)));
    }

    @PostMapping("/{id}/cancel")
    public ResponseEntity<OrderResponse> cancel(@PathVariable UUID id, JwtAuthenticationToken authentication) {
        var order = orders.cancel(id, authentication.getToken().getSubject(), isAdmin(authentication));
        return ResponseEntity.accepted().body(OrderResponse.from(order));
    }

    @PatchMapping("/{id}/pickup")
    public OrderResponse pickUp(@PathVariable UUID id) {
        return OrderResponse.from(orders.pickUp(id));
    }

    private boolean isAdmin(JwtAuthenticationToken authentication) {
        return authentication.getAuthorities().stream().anyMatch(role -> "ROLE_ADMIN".equals(role.getAuthority()));
    }
}
