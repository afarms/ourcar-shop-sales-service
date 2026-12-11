package com.ourcar.sales.order.core.gateway;

import com.ourcar.sales.order.core.entity.Order;

import java.util.Optional;
import java.util.UUID;

public interface OrderGateway {
    boolean claimCreation(String subject, String key, String requestHash, UUID orderId);
    Creation findCreation(String subject, String key);
    Optional<Order> findById(UUID id);
    Optional<Order> lock(UUID id);
    void create(Order order);
    void update(Order order);

    record Creation(String requestHash, Order order) {}
}
