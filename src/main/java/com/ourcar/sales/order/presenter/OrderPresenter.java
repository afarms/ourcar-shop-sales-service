package com.ourcar.sales.order.presenter;

import com.ourcar.sales.order.core.entity.Order;
import com.ourcar.sales.order.interfaceadapter.dto.OrderData;

public final class OrderPresenter {
    public OrderData present(Order order) {
        return new OrderData(order.id(), order.vehicleUnitId(), order.status().name(), order.amount(),
                order.amount() == null ? null : "BRL", order.createdAt(), order.cancelRequestedAt(),
                order.pickedUpAt(), order.cancelReason() == null ? null : order.cancelReason().name());
    }
}
