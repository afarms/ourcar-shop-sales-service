package com.ourcar.sales.order.infrastructure.persistence.entity;

import com.ourcar.sales.order.core.entity.Order;
import com.ourcar.sales.order.core.enums.CancelReason;
import com.ourcar.sales.order.core.enums.OrderStatus;
import jakarta.persistence.*;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "orders")
public class OrderJpaEntity {
    @Id private UUID id;
    private UUID sagaId;
    private UUID correlationId;
    private String buyerSub;
    private UUID buyerId;
    private UUID vehicleUnitId;
    @Enumerated(EnumType.STRING) private OrderStatus status;
    private BigDecimal amount;
    private UUID inventoryConfirmationMessageId;
    private Instant createdAt;
    private Instant cancelRequestedAt;
    private Instant pickedUpAt;
    @Enumerated(EnumType.STRING) private CancelReason cancelReason;
    private long sagaVersion;

    protected OrderJpaEntity() {}

    public OrderJpaEntity(Order order) {
        id = order.id();
        sagaId = order.sagaId();
        correlationId = order.correlationId();
        buyerSub = order.buyerSub();
        buyerId = order.buyerId();
        vehicleUnitId = order.vehicleUnitId();
        createdAt = order.createdAt();
        apply(order);
    }

    public void apply(Order order) {
        status = order.status();
        amount = order.amount();
        inventoryConfirmationMessageId = order.inventoryConfirmationMessageId();
        cancelRequestedAt = order.cancelRequestedAt();
        pickedUpAt = order.pickedUpAt();
        cancelReason = order.cancelReason();
        sagaVersion = order.sagaVersion();
    }

    public Order toDomain() {
        return new Order(id, sagaId, correlationId, buyerSub, buyerId, vehicleUnitId, status, amount,
                inventoryConfirmationMessageId, createdAt, cancelRequestedAt, pickedUpAt, cancelReason, sagaVersion);
    }
}
