package com.ourcar.sales.order.infrastructure.messaging;

import com.ourcar.sales.order.infrastructure.persistence.adapter.SalesMessageStore;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Profile;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;
import software.amazon.awssdk.services.sqs.SqsClient;

@Component
@Profile("prod")
class SalesOutboxPublisher {
    private static final Logger LOG = LoggerFactory.getLogger(SalesOutboxPublisher.class);
    private final SqsClient sqs;
    private final SalesMessageStore store;
    private final TransactionTemplate transactions;
    private final String queueUrl;

    SalesOutboxPublisher(SqsClient sqs, SalesMessageStore store, TransactionTemplate transactions,
                             @Value("${sales.aws.orchestrator-queue-url}") String queueUrl) {
        this.sqs = sqs;
        this.store = store;
        this.transactions = transactions;
        this.queueUrl = queueUrl;
    }

    @Scheduled(fixedDelay = 1000)
    void publish() {
        try {
            for (int sent = 0; sent < 10; sent++) {
                if (!Boolean.TRUE.equals(transactions.execute(status -> publishNext()))) {
                    return;
                }
            }
        } catch (RuntimeException exception) {
            LOG.warn("Sales outbox send failed and will be retried. error={}", exception.getClass().getSimpleName());
        }
    }

    private boolean publishNext() {
        var pending = store.lockNextResponse();
        if (pending.isEmpty()) {
            return false;
        }
        var response = pending.orElseThrow();
        sqs.sendMessage(request -> request.queueUrl(queueUrl).messageBody(response.body()));
        store.markPublished(response.messageId());
        return true;
    }
}
