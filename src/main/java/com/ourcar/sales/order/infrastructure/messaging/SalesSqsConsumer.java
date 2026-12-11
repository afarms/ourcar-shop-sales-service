package com.ourcar.sales.order.infrastructure.messaging;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Profile;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import software.amazon.awssdk.services.sqs.SqsClient;

@Component
@Profile("prod")
class SalesSqsConsumer {
    private static final Logger LOG = LoggerFactory.getLogger(SalesSqsConsumer.class);
    private final SqsClient sqs;
    private final SalesCommandHandler handler;
    private final String queueUrl;

    SalesSqsConsumer(SqsClient sqs, SalesCommandHandler handler,
                         @Value("${sales.aws.command-queue-url}") String queueUrl) {
        this.sqs = sqs;
        this.handler = handler;
        this.queueUrl = queueUrl;
    }

    @Scheduled(fixedDelay = 1000)
    void poll() {
        try {
            var response = sqs.receiveMessage(request -> request.queueUrl(queueUrl)
                    .waitTimeSeconds(10).maxNumberOfMessages(1));
            for (var message : response.messages()) {
                try {
                    handler.handle(message.body());
                    sqs.deleteMessage(request -> request.queueUrl(queueUrl).receiptHandle(message.receiptHandle()));
                } catch (RuntimeException exception) {
                    LOG.warn("Sales command will be retried. messageId={}, error={}",
                            message.messageId(), exception.getClass().getSimpleName());
                }
            }
        } catch (RuntimeException exception) {
            LOG.warn("Sales SQS receive failed. error={}", exception.getClass().getSimpleName());
        }
    }
}
