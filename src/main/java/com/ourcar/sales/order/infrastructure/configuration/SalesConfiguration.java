package com.ourcar.sales.order.infrastructure.configuration;

import com.ourcar.sales.order.core.gateway.OrderGateway;
import com.ourcar.sales.order.core.gateway.SalesEventGateway;
import com.ourcar.sales.order.core.usecase.ProcessSalesCommand;
import com.ourcar.sales.order.core.usecase.inputport.OrderOperations;
import com.ourcar.sales.order.core.usecase.inputport.ProcessSalesCommandInputPort;
import com.ourcar.sales.order.interfaceadapter.controller.OrderController;
import com.ourcar.sales.order.presenter.OrderPresenter;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.Clock;

@Configuration
class SalesConfiguration {
    @Bean
    Clock salesClock() {
        return Clock.systemUTC();
    }

    @Bean
    ProcessSalesCommandInputPort processSalesCommand(OrderGateway orders, SalesEventGateway events, Clock clock) {
        return new ProcessSalesCommand(orders, events, clock);
    }

    @Bean
    OrderController orderController(OrderOperations operations) {
        return new OrderController(operations, new OrderPresenter());
    }
}
