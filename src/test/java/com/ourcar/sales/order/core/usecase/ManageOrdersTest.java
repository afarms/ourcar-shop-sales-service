package com.ourcar.sales.order.core.usecase;

import com.ourcar.sales.order.core.entity.Order;
import com.ourcar.sales.order.core.enums.OrderStatus;
import com.ourcar.sales.order.core.event.SalesEvent;
import com.ourcar.sales.order.core.exception.BuyerIdentityException;
import com.ourcar.sales.order.core.exception.OrderConflictException;
import com.ourcar.sales.order.core.exception.OrderNotFoundException;
import com.ourcar.sales.order.core.gateway.OrderGateway;
import com.ourcar.sales.order.core.gateway.SalesEventGateway;
import com.ourcar.sales.order.core.usecase.inputport.OrderOperations;
import com.ourcar.sales.order.core.valueobject.BuyerIdentity;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class ManageOrdersTest {
    private final OrderGateway orders = mock(OrderGateway.class);
    private final SalesEventGateway events = mock(SalesEventGateway.class);
    private final Instant now = Instant.parse("2026-12-09T15:00:00Z");
    private final ManageOrders useCase = new ManageOrders(orders, events, Clock.fixed(now, ZoneOffset.UTC));
    private final UUID ownerId = UUID.fromString("60000000-0000-0000-0000-000000000006");
    private final BuyerIdentity owner = new BuyerIdentity(ownerId.toString(), "buyer@example.com");
    private final UUID unit = UUID.randomUUID();

    @Test
    void usesTheJwtSubjectAsBuyerIdInTheOrderAndEvent() {
        //arrange
        when(orders.claimCreation(eq(owner.subject()), eq("create"), matches("[0-9a-f]{64}"), any()))
                .thenReturn(true);

        //act
        var order = useCase.create(owner, "create", unit);

        //assert
        assertThat(order.status()).isEqualTo(OrderStatus.PENDING);
        assertThat(order.buyerSub()).isEqualTo(owner.subject());
        assertThat(order.buyerId()).isEqualTo(ownerId);
        assertThat(order.toString()).doesNotContain(owner.email(), owner.subject());

        //verify
        verify(orders).create(order);
        verify(events).enqueue(argThat(event -> event.orderId().equals(order.id())
                && event.payload().equals(new SalesEvent.Created(ownerId, unit, owner.email()))));
    }

    @Test
    void rejectsSubjectsOutsideTheRegisterUuidFormat() {
        assertThat(catchThrowable(() -> new BuyerIdentity("1-1-1-1-1", owner.email())))
                .isInstanceOf(BuyerIdentityException.class);
    }

    @Test
    void rejectsReusingAKeyWithAnotherPayloadBeforeWritingAnyEvent() {
        //arrange
        var original = Order.pending(UUID.randomUUID(), owner, UUID.randomUUID(), now);
        when(orders.findCreation(owner.subject(), "create")).thenReturn(new OrderGateway.Creation("other-hash", original));

        //act
        var error = catchThrowable(() -> useCase.create(owner, "create", unit));

        //assert
        assertThat(error).isInstanceOf(OrderConflictException.class);

        //verify
        verify(orders, never()).create(any());
        verifyNoInteractions(events);
    }

    @Test
    void rejectsForeignOwnershipAndPreventsPickupAfterRecordingCancellation() {
        //arrange
        var order = Order.pending(UUID.randomUUID(), owner, unit, now)
                .complete(new BigDecimal("125.00"), UUID.randomUUID(), 2).requestCancellation(now);
        when(orders.findById(order.id())).thenReturn(Optional.of(order));
        when(orders.lock(order.id())).thenReturn(Optional.of(order));

        //act
        var foreign = catchThrowable(() -> useCase.get(order.id(), new OrderOperations.Actor("other", false)));
        var blocked = catchThrowable(() -> useCase.pickUp(order.id()));

        //assert
        assertThat(foreign).isInstanceOf(OrderNotFoundException.class);
        assertThat(blocked).isInstanceOf(OrderConflictException.class);

        //verify
        verify(orders, never()).update(any());
        verifyNoInteractions(events);
    }
}
