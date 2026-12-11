package com.ourcar.sales.order.interfaceadapter.dto;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

public record OrderData(UUID id, UUID vehicleUnitId, String status, BigDecimal amount, String currency,
                        Instant createdAt, Instant cancelRequestedAt, Instant pickedUpAt, String cancelReason) {}
