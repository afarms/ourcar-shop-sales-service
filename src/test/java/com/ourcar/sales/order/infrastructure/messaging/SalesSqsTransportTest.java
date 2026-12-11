package com.ourcar.sales.order.infrastructure.messaging;

import com.ourcar.sales.order.infrastructure.persistence.adapter.SalesMessageStore;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.SimpleTransactionStatus;
import org.springframework.transaction.support.TransactionTemplate;
import software.amazon.awssdk.services.sqs.SqsClient;
import software.amazon.awssdk.services.sqs.model.DeleteMessageRequest;
import software.amazon.awssdk.services.sqs.model.Message;
import software.amazon.awssdk.services.sqs.model.ReceiveMessageRequest;
import software.amazon.awssdk.services.sqs.model.ReceiveMessageResponse;
import software.amazon.awssdk.services.sqs.model.SendMessageRequest;
import software.amazon.awssdk.services.sqs.model.SendMessageResponse;

import java.util.ArrayList;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Consumer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class SalesSqsTransportTest {
    private final SqsClient sqs = mock(SqsClient.class);
    private final SalesCommandHandler handler = mock(SalesCommandHandler.class);

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void acknowledgesOnlySuccessfullyProcessedCommands(boolean processed) {
        //arrange
        var message = Message.builder().messageId("message").receiptHandle("receipt").body("command").build();
        when(sqs.receiveMessage(org.mockito.ArgumentMatchers.<Consumer<ReceiveMessageRequest.Builder>>any())).thenReturn(ReceiveMessageResponse.builder().messages(message).build());
        if (!processed) {
            doThrow(new IllegalArgumentException()).when(handler).handle("command");
        }
        var consumer = new SalesSqsConsumer(sqs, handler, "sales-queue");

        //act
        consumer.poll();

        //verify
        if (processed) {
            var order = inOrder(handler, sqs);
            order.verify(handler).handle("command");
            order.verify(sqs).deleteMessage(org.mockito.ArgumentMatchers.<Consumer<DeleteMessageRequest.Builder>>any());
        } else {
            verify(handler).handle("command");
            verify(sqs, never()).deleteMessage(org.mockito.ArgumentMatchers.<Consumer<DeleteMessageRequest.Builder>>any());
        }
    }

    @Test
    void retriesTheSamePersistedEventAndMarksItPublishedAfterSuccess() {
        //arrange
        var store = mock(SalesMessageStore.class);
        var manager = mock(PlatformTransactionManager.class);
        when(manager.getTransaction(any())).thenAnswer(call -> new SimpleTransactionStatus());
        var pending = new SalesMessageStore.PendingResponse(UUID.randomUUID(), "{\"messageId\":\"stable-event\"}");
        when(store.lockNextResponse()).thenReturn(Optional.of(pending)).thenReturn(Optional.of(pending))
                .thenReturn(Optional.empty());
        var sends = new ArrayList<SendMessageRequest>();
        when(sqs.sendMessage(org.mockito.ArgumentMatchers.<Consumer<SendMessageRequest.Builder>>any())).thenAnswer(call -> {
            var builder = SendMessageRequest.builder();
            call.<Consumer<SendMessageRequest.Builder>>getArgument(0).accept(builder);
            sends.add(builder.build());
            if (sends.size() == 1) {
                throw new IllegalStateException("Simulated timeout");
            }
            return SendMessageResponse.builder().build();
        });
        var publisher = new SalesOutboxPublisher(sqs, store, new TransactionTemplate(manager), "orchestrator-queue");

        //act
        publisher.publish();
        publisher.publish();

        //assert
        assertThat(sends).containsExactly(
                SendMessageRequest.builder().queueUrl("orchestrator-queue").messageBody(pending.body()).build(),
                SendMessageRequest.builder().queueUrl("orchestrator-queue").messageBody(pending.body()).build());

        //verify
        var order = inOrder(manager, store);
        order.verify(manager).rollback(any());
        order.verify(store).markPublished(pending.messageId());
        order.verify(manager).commit(any());
        verify(store).markPublished(pending.messageId());
    }
}
