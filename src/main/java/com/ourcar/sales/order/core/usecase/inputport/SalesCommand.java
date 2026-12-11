package com.ourcar.sales.order.core.usecase.inputport;

import com.ourcar.sales.order.core.enums.CancelReason;

import java.math.BigDecimal;
import java.util.UUID;

public record SalesCommand(UUID messageId, UUID sagaId, UUID correlationId, UUID orderId, long version,
                           Decision decision) {
    public sealed interface Decision permits Reserve, Complete, Cancel {}
    public record Reserve(BigDecimal amount) implements Decision {}
    public record Complete(BigDecimal amount, UUID inventoryConfirmationMessageId) implements Decision {}
    public record Cancel(CancelReason reason) implements Decision {}
}
