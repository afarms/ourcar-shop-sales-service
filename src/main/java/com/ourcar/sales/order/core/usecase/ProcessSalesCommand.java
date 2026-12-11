package com.ourcar.sales.order.core.usecase;

import com.ourcar.sales.order.core.entity.Order;
import com.ourcar.sales.order.core.enums.OrderStatus;
import com.ourcar.sales.order.core.event.SalesEvent;
import com.ourcar.sales.order.core.event.SalesEvent.ActionApplied;
import com.ourcar.sales.order.core.exception.OrderNotFoundException;
import com.ourcar.sales.order.core.gateway.OrderGateway;
import com.ourcar.sales.order.core.gateway.SalesEventGateway;
import com.ourcar.sales.order.core.usecase.inputport.ProcessSalesCommandInputPort;
import com.ourcar.sales.order.core.usecase.inputport.SalesCommand;

import java.time.Clock;
import java.util.UUID;

public final class ProcessSalesCommand implements ProcessSalesCommandInputPort {
    private final OrderGateway orders;
    private final SalesEventGateway events;
    private final Clock clock;

    public ProcessSalesCommand(OrderGateway orders, SalesEventGateway events, Clock clock) {
        this.orders = orders;
        this.events = events;
        this.clock = clock;
    }

    @Override
    public void execute(SalesCommand command) {
        var order = orders.lock(command.orderId()).orElseThrow(OrderNotFoundException::new);
        if (!order.sagaId().equals(command.sagaId()) || !order.correlationId().equals(command.correlationId())) {
            throw new IllegalArgumentException("Envelope does not match the order.");
        }
        if (command.version() < order.sagaVersion() || order.status() == OrderStatus.REMOVED) {
            return;
        }
        if (command.decision() instanceof SalesCommand.Cancel cancel) {
            cancel(order, command, cancel);
            return;
        }
        if (order.cancelRequestedAt() != null || order.status() == OrderStatus.CANCELED) {
            return;
        }
        switch (command.decision()) {
            case SalesCommand.Reserve reserve -> {
                if (order.status() == OrderStatus.PENDING || order.status() == OrderStatus.RESERVED) {
                    orders.update(order.reserve(reserve.amount(), command.version()));
                }
            }
            case SalesCommand.Complete complete -> {
                var updated = order.complete(complete.amount(), complete.inventoryConfirmationMessageId(), command.version());
                orders.update(updated);
                acknowledge(order, command, ActionApplied.Action.CompleteOrder, OrderStatus.WAITING_PICKUP);
            }
            case SalesCommand.Cancel ignored -> throw new IllegalStateException("Cancel must be handled before fulfillment.");
        }
    }

    private void cancel(Order order, SalesCommand command, SalesCommand.Cancel cancel) {
        if (order.status() == OrderStatus.CANCELED && order.cancelReason() != cancel.reason()) {
            return;
        }
        orders.update(order.cancel(cancel.reason(), command.version()));
        acknowledge(order, command, ActionApplied.Action.CancelOrder, OrderStatus.CANCELED);
    }

    private void acknowledge(Order original, SalesCommand command, ActionApplied.Action action, OrderStatus target) {
        var result = original.status() == target ? ActionApplied.Result.ALREADY_APPLIED : ActionApplied.Result.APPLIED;
        events.enqueue(new SalesEvent(UUID.randomUUID(), original.sagaId(), original.correlationId(),
                clock.instant(), command.version(), original.id(), new ActionApplied(command.messageId(), action, result)));
    }
}
