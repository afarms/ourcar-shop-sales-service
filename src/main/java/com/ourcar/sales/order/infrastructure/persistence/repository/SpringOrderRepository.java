package com.ourcar.sales.order.infrastructure.persistence.repository;

import com.ourcar.sales.order.infrastructure.persistence.entity.OrderJpaEntity;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

import java.util.Optional;
import java.util.UUID;

public interface SpringOrderRepository extends JpaRepository<OrderJpaEntity, UUID> {
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select purchase from OrderJpaEntity purchase where purchase.id = :id")
    Optional<OrderJpaEntity> lock(UUID id);
}
