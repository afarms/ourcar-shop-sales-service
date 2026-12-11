--liquibase formatted sql

--changeset sales:000001
CREATE TABLE orders (
    id UUID PRIMARY KEY,
    saga_id UUID NOT NULL UNIQUE,
    correlation_id UUID NOT NULL,
    buyer_sub VARCHAR(255) NOT NULL,
    buyer_id UUID NOT NULL,
    vehicle_unit_id UUID NOT NULL,
    status VARCHAR(20) NOT NULL CHECK (status IN ('PENDING','RESERVED','WAITING_PICKUP','CANCELED','REMOVED')),
    amount NUMERIC(19,2) CHECK (amount > 0),
    inventory_confirmation_message_id UUID,
    created_at TIMESTAMPTZ NOT NULL,
    cancel_requested_at TIMESTAMPTZ,
    picked_up_at TIMESTAMPTZ,
    cancel_reason VARCHAR(30) CHECK (cancel_reason IN ('VEHICLE_UNAVAILABLE','PAYMENT_DECLINED','PAYMENT_EXPIRED','CUSTOMER_CANCELED')),
    saga_version BIGINT NOT NULL CHECK (saga_version >= 0),
    CHECK ((status = 'REMOVED') = (picked_up_at IS NOT NULL)),
    CHECK ((status = 'CANCELED') = (cancel_reason IS NOT NULL)),
    CHECK (status NOT IN ('RESERVED','WAITING_PICKUP','REMOVED') OR amount IS NOT NULL),
    CHECK (status NOT IN ('WAITING_PICKUP','REMOVED') OR inventory_confirmation_message_id IS NOT NULL)
);

CREATE TABLE order_idempotency (
    buyer_sub VARCHAR(255) NOT NULL,
    idempotency_key VARCHAR(128) NOT NULL,
    request_hash VARCHAR(64) NOT NULL,
    order_id UUID NOT NULL UNIQUE REFERENCES orders(id) DEFERRABLE INITIALLY DEFERRED,
    PRIMARY KEY (buyer_sub, idempotency_key)
);
