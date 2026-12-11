package com.ourcar.sales.order.core.usecase.inputport;

import com.ourcar.sales.order.core.entity.Order;
import com.ourcar.sales.order.core.valueobject.BuyerIdentity;

import java.util.UUID;

public interface OrderOperations {
    Order create(BuyerIdentity buyer, String key, UUID unit);
    Order get(UUID id, Actor actor);
    Order cancel(UUID id, Actor actor);
    Order pickUp(UUID id);

    record Actor(String subject, boolean admin) {}
}
