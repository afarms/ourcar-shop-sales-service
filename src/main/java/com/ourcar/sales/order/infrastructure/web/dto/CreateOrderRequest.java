package com.ourcar.sales.order.infrastructure.web.dto;

import jakarta.validation.constraints.NotNull;

import java.util.UUID;

public record CreateOrderRequest(@NotNull UUID vehicleUnitId) {}
