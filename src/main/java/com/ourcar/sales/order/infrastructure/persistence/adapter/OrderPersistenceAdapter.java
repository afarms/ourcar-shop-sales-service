package com.ourcar.sales.order.infrastructure.persistence.adapter;

import com.ourcar.sales.order.core.entity.Order;
import com.ourcar.sales.order.core.gateway.OrderGateway;
import com.ourcar.sales.order.infrastructure.persistence.entity.OrderJpaEntity;
import com.ourcar.sales.order.infrastructure.persistence.repository.SpringOrderRepository;
import jakarta.persistence.EntityManager;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.util.Optional;
import java.util.UUID;

@Repository
public class OrderPersistenceAdapter implements OrderGateway {
    private final SpringOrderRepository orders;
    private final JdbcTemplate jdbc;
    private final EntityManager entities;

    public OrderPersistenceAdapter(SpringOrderRepository orders, JdbcTemplate jdbc, EntityManager entities) {
        this.orders = orders;
        this.jdbc = jdbc;
        this.entities = entities;
    }

    @Override
    public boolean claimCreation(String subject, String key, String requestHash, UUID orderId) {
        return jdbc.update("""
                INSERT INTO order_idempotency (buyer_sub, idempotency_key, request_hash, order_id) VALUES (?, ?, ?, ?)
                ON CONFLICT (buyer_sub, idempotency_key) DO NOTHING
                """, subject, key, requestHash, orderId) == 1;
    }

    @Override
    public Creation findCreation(String subject, String key) {
        var saved = jdbc.queryForObject("""
                SELECT order_id, request_hash FROM order_idempotency WHERE buyer_sub = ? AND idempotency_key = ?
                """, (row, number) -> new SavedCreation(row.getObject("order_id", UUID.class),
                row.getString("request_hash")), subject, key);
        return new Creation(saved.hash(), findById(saved.orderId()).orElseThrow());
    }

    @Override
    public Optional<Order> findById(UUID id) {
        return orders.findById(id).map(OrderJpaEntity::toDomain);
    }

    @Override
    public Optional<Order> lock(UUID id) {
        return orders.lock(id).map(OrderJpaEntity::toDomain);
    }

    @Override
    public void create(Order order) {
        entities.persist(new OrderJpaEntity(order));
    }

    @Override
    public void update(Order order) {
        orders.findById(order.id()).orElseThrow().apply(order);
    }

    private record SavedCreation(UUID orderId, String hash) {}
}
