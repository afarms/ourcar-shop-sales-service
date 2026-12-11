package com.ourcar.sales.order.interfaceadapter.controller;

import com.ourcar.sales.order.core.usecase.inputport.OrderOperations;
import com.ourcar.sales.order.core.usecase.inputport.OrderOperations.Actor;
import com.ourcar.sales.order.core.valueobject.BuyerIdentity;
import com.ourcar.sales.order.interfaceadapter.dto.OrderData;
import com.ourcar.sales.order.presenter.OrderPresenter;

import java.util.UUID;

public final class OrderController {
    private final OrderOperations orders;
    private final OrderPresenter presenter;

    public OrderController(OrderOperations orders, OrderPresenter presenter) {
        this.orders = orders;
        this.presenter = presenter;
    }

    public OrderData create(String subject, String email, String key, UUID unit) {
        return presenter.present(orders.create(new BuyerIdentity(subject, email), key, unit));
    }

    public OrderData get(UUID id, String subject, boolean admin) {
        return presenter.present(orders.get(id, new Actor(subject, admin)));
    }

    public OrderData cancel(UUID id, String subject, boolean admin) {
        return presenter.present(orders.cancel(id, new Actor(subject, admin)));
    }

    public OrderData pickUp(UUID id) {
        return presenter.present(orders.pickUp(id));
    }
}
