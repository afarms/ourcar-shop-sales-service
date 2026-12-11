package com.ourcar.sales.order.core.entity;

import com.ourcar.sales.order.core.enums.CancelReason;
import com.ourcar.sales.order.core.enums.OrderStatus;
import com.ourcar.sales.order.core.exception.OrderConflictException;
import com.ourcar.sales.order.core.valueobject.BuyerIdentity;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

public record Order(UUID id, UUID sagaId, UUID correlationId, String buyerSub, UUID buyerId, UUID vehicleUnitId,
                    OrderStatus status, BigDecimal amount, UUID inventoryConfirmationMessageId, Instant createdAt,
                    Instant cancelRequestedAt, Instant pickedUpAt, CancelReason cancelReason, long sagaVersion) {
    public static Order pending(UUID id, BuyerIdentity buyer, UUID unit, Instant now) {
        return new Order(id, UUID.randomUUID(), UUID.randomUUID(), buyer.subject(), buyer.buyerId(), unit,
                OrderStatus.PENDING, null, null, now, null, null, null, 0);
    }

    public Order originalResponse() {
        return new Order(id, sagaId, correlationId, buyerSub, buyerId, vehicleUnitId,
                OrderStatus.PENDING, null, null, createdAt, null, null, null, 0);
    }

    public Order requestCancellation(Instant now) {
        if (status == OrderStatus.REMOVED) {
            throw new OrderConflictException("ORDER_ALREADY_PICKED_UP", "O pedido já foi retirado.");
        }
        if (status == OrderStatus.CANCELED || cancelRequestedAt != null) {
            return this;
        }
        return transition(status, amount, inventoryConfirmationMessageId, now, null, null, sagaVersion);
    }

    public Order pickUp(Instant now) {
        if (status != OrderStatus.WAITING_PICKUP || cancelRequestedAt != null) {
            throw new OrderConflictException("ORDER_NOT_READY_FOR_PICKUP", "O pedido não está disponível para retirada.");
        }
        return transition(OrderStatus.REMOVED, amount, inventoryConfirmationMessageId,
                null, now, null, sagaVersion);
    }

    public Order reserve(BigDecimal reservedAmount, long version) {
        checkPrice(reservedAmount);
        return transition(OrderStatus.RESERVED, reservedAmount, null, null, null, null, version);
    }

    public Order complete(BigDecimal finalAmount, UUID confirmation, long version) {
        checkPrice(finalAmount);
        if (inventoryConfirmationMessageId != null && !inventoryConfirmationMessageId.equals(confirmation)) {
            throw new IllegalArgumentException("Inventory confirmation does not match the order.");
        }
        return transition(OrderStatus.WAITING_PICKUP, finalAmount, confirmation, null, null, null, version);
    }

    public Order cancel(CancelReason reason, long version) {
        return transition(OrderStatus.CANCELED, amount, inventoryConfirmationMessageId,
                cancelRequestedAt, null, reason, version);
    }

    private void checkPrice(BigDecimal expected) {
        if (amount != null && amount.compareTo(expected) != 0) {
            throw new IllegalArgumentException("Frozen amount does not match the order.");
        }
    }

    private Order transition(OrderStatus nextStatus, BigDecimal nextAmount, UUID confirmation, Instant cancelAt,
                             Instant pickupAt, CancelReason reason, long version) {
        return new Order(id, sagaId, correlationId, buyerSub, buyerId, vehicleUnitId, nextStatus, nextAmount,
                confirmation, createdAt, cancelAt, pickupAt, reason, version);
    }

    @Override
    public String toString() {
        return "Order[id=" + id + ", status=" + status + "]";
    }
}
