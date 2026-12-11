package com.ourcar.sales.order.core.usecase.inputport;

public interface ProcessSalesCommandInputPort {
    void execute(SalesCommand command);
}
