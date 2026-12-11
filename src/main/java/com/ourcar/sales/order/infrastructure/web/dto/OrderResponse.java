package com.ourcar.sales.order.infrastructure.web.dto;

import com.ourcar.sales.order.interfaceadapter.dto.OrderData;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

public record OrderResponse(UUID id, UUID vehicleUnitId, String status, BigDecimal amount, String currency,
                            Instant createdAt, Instant cancelRequestedAt, Instant pickedUpAt, String cancelReason) {
    public static OrderResponse from(OrderData data) {
        return new OrderResponse(data.id(), data.vehicleUnitId(), data.status(), data.amount(), data.currency(),
                data.createdAt(), data.cancelRequestedAt(), data.pickedUpAt(), data.cancelReason());
    }
}
