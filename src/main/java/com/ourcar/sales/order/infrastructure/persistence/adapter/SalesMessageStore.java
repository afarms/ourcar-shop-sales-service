package com.ourcar.sales.order.infrastructure.persistence.adapter;

import com.ourcar.sales.order.core.event.SalesEvent;
import com.ourcar.sales.order.core.gateway.SalesEventGateway;
import com.ourcar.sales.order.infrastructure.messaging.SalesEnvelopeCodec;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.util.Optional;
import java.util.UUID;

@Repository
public class SalesMessageStore implements SalesEventGateway {
    private final JdbcTemplate jdbc;
    private final SalesEnvelopeCodec codec;

    public SalesMessageStore(JdbcTemplate jdbc, SalesEnvelopeCodec codec) {
        this.jdbc = jdbc;
        this.codec = codec;
    }

    public boolean claim(UUID messageId) {
        return jdbc.update("INSERT INTO sales_inbox (message_id) VALUES (?) ON CONFLICT DO NOTHING", messageId) == 1;
    }

    @Override
    public void enqueue(SalesEvent event) {
        jdbc.update("INSERT INTO sales_outbox (message_id, body) VALUES (?, ?)", event.messageId(), codec.write(event));
    }

    public Optional<PendingResponse> lockNextResponse() {
        return jdbc.query("""
                SELECT message_id, body FROM sales_outbox WHERE published_at IS NULL
                ORDER BY created_at, message_id LIMIT 1 FOR UPDATE SKIP LOCKED
                """, (row, index) -> new PendingResponse(row.getObject("message_id", UUID.class),
                row.getString("body"))).stream().findFirst();
    }

    public void markPublished(UUID messageId) {
        jdbc.update("UPDATE sales_outbox SET published_at = CURRENT_TIMESTAMP WHERE message_id = ?", messageId);
    }

    public record PendingResponse(UUID messageId, String body) {
        @Override
        public String toString() {
            return "PendingResponse[messageId=" + messageId + "]";
        }
    }
}
