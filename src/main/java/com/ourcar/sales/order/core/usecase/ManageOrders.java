package com.ourcar.sales.order.core.usecase;

import com.ourcar.sales.order.core.entity.Order;
import com.ourcar.sales.order.core.event.SalesEvent;
import com.ourcar.sales.order.core.exception.OrderConflictException;
import com.ourcar.sales.order.core.exception.OrderNotFoundException;
import com.ourcar.sales.order.core.gateway.OrderGateway;
import com.ourcar.sales.order.core.gateway.SalesEventGateway;
import com.ourcar.sales.order.core.usecase.inputport.OrderOperations;
import com.ourcar.sales.order.core.valueobject.BuyerIdentity;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.HexFormat;
import java.util.UUID;

public final class ManageOrders implements OrderOperations {
    private final OrderGateway orders;
    private final SalesEventGateway events;
    private final Clock clock;

    public ManageOrders(OrderGateway orders, SalesEventGateway events, Clock clock) {
        this.orders = orders;
        this.events = events;
        this.clock = clock;
    }

    @Override
    public Order create(BuyerIdentity buyer, String key, UUID unit) {
        if (key == null || !key.matches("[!-~]{1,128}")) {
            throw new IllegalArgumentException("Idempotency-Key inválida.");
        }
        var requestHash = fingerprint(unit);
        var id = UUID.randomUUID();
        if (!orders.claimCreation(buyer.subject(), key, requestHash, id)) {
            var previous = orders.findCreation(buyer.subject(), key);
            if (!requestHash.equals(previous.requestHash())) {
                throw new OrderConflictException("IDEMPOTENCY_CONFLICT", "A chave já foi usada com outro veículo.");
            }
            return previous.order().originalResponse();
        }
        var order = Order.pending(id, buyer, unit, now());
        orders.create(order);
        publish(order, order.createdAt(), new SalesEvent.Created(order.buyerId(), unit, buyer.email()));
        return order;
    }

    @Override
    public Order get(UUID id, Actor actor) {
        return orders.findById(id).filter(order -> canAccess(order, actor)).orElseThrow(OrderNotFoundException::new);
    }

    @Override
    public Order cancel(UUID id, Actor actor) {
        var current = orders.lock(id).filter(order -> canAccess(order, actor)).orElseThrow(OrderNotFoundException::new);
        var updated = current.requestCancellation(now());
        if (updated != current) {
            orders.update(updated);
            var at = updated.cancelRequestedAt();
            publish(updated, at, new SalesEvent.CancellationRequested(updated.buyerId(), updated.vehicleUnitId(), at));
        }
        return updated;
    }

    @Override
    public Order pickUp(UUID id) {
        var updated = orders.lock(id).orElseThrow(OrderNotFoundException::new).pickUp(now());
        orders.update(updated);
        publish(updated, updated.pickedUpAt(), new SalesEvent.PickedUp(updated.pickedUpAt()));
        return updated;
    }

    private boolean canAccess(Order order, Actor actor) {
        return actor.admin() || order.buyerSub().equals(actor.subject());
    }

    private void publish(Order order, Instant at, SalesEvent.Payload payload) {
        events.enqueue(new SalesEvent(UUID.randomUUID(), order.sagaId(), order.correlationId(),
                at, null, order.id(), payload));
    }

    private Instant now() {
        return clock.instant().truncatedTo(ChronoUnit.MICROS);
    }

    private String fingerprint(UUID unit) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(unit.toString().getBytes(StandardCharsets.US_ASCII)));
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 unavailable", exception);
        }
    }
}
