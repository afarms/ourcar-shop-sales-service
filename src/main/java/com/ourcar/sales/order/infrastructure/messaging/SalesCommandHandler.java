package com.ourcar.sales.order.infrastructure.messaging;

import com.ourcar.sales.order.core.usecase.inputport.ProcessSalesCommandInputPort;
import com.ourcar.sales.order.infrastructure.persistence.adapter.SalesMessageStore;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class SalesCommandHandler {
    private final SalesEnvelopeCodec codec;
    private final SalesMessageStore store;
    private final ProcessSalesCommandInputPort process;

    public SalesCommandHandler(SalesEnvelopeCodec codec, SalesMessageStore store, ProcessSalesCommandInputPort process) {
        this.codec = codec;
        this.store = store;
        this.process = process;
    }

    @Transactional
    public void handle(String body) {
        var command = codec.read(body);
        if (store.claim(command.messageId())) {
            process.execute(command);
        }
    }
}
