package com.ourcar.sales.order.core.event;

import java.time.Instant;
import java.util.UUID;

public record SalesEvent(UUID messageId, UUID sagaId, UUID correlationId, Instant timestamp,
                         Long sagaVersion, UUID orderId, Payload payload) {
    public sealed interface Payload permits Created, CancellationRequested, PickedUp, ActionApplied {}

    public record Created(UUID buyerId, UUID vehicleUnitId, String buyerEmail) implements Payload {
        @Override
        public String toString() {
            return "Created[REDACTED]";
        }
    }

    public record CancellationRequested(UUID buyerId, UUID vehicleUnitId, Instant requestedAt) implements Payload {}

    public record PickedUp(Instant pickedUpAt) implements Payload {}

    public record ActionApplied(UUID appliedMessageId, Action action, Result result) implements Payload {
        public enum Action { CompleteOrder, CancelOrder }
        public enum Result { APPLIED, ALREADY_APPLIED }
    }
}
