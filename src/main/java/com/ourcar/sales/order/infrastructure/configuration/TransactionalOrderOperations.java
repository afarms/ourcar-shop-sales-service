package com.ourcar.sales.order.infrastructure.configuration;

import com.ourcar.sales.order.core.entity.Order;
import com.ourcar.sales.order.core.gateway.OrderGateway;
import com.ourcar.sales.order.core.gateway.SalesEventGateway;
import com.ourcar.sales.order.core.usecase.ManageOrders;
import com.ourcar.sales.order.core.usecase.inputport.OrderOperations;
import com.ourcar.sales.order.core.valueobject.BuyerIdentity;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.util.UUID;

@Service
public class TransactionalOrderOperations implements OrderOperations {
    private final OrderOperations orders;

    public TransactionalOrderOperations(OrderGateway orderGateway, SalesEventGateway events, Clock clock) {
        orders = new ManageOrders(orderGateway, events, clock);
    }

    @Override
    @Transactional
    public Order create(BuyerIdentity buyer, String key, UUID unit) {
        return orders.create(buyer, key, unit);
    }

    @Override
    @Transactional(readOnly = true)
    public Order get(UUID id, Actor actor) {
        return orders.get(id, actor);
    }

    @Override
    @Transactional
    public Order cancel(UUID id, Actor actor) {
        return orders.cancel(id, actor);
    }

    @Override
    @Transactional
    public Order pickUp(UUID id) {
        return orders.pickUp(id);
    }
}
