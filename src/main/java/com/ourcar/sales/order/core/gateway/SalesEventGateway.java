package com.ourcar.sales.order.core.gateway;

import com.ourcar.sales.order.core.event.SalesEvent;

public interface SalesEventGateway {
    void enqueue(SalesEvent event);
}
