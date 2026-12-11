--liquibase formatted sql

--changeset sales:000002
CREATE TABLE sales_inbox (
    message_id UUID PRIMARY KEY,
    processed_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE sales_outbox (
    message_id UUID PRIMARY KEY,
    body TEXT NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    published_at TIMESTAMPTZ
);

CREATE INDEX ix_sales_outbox_pending ON sales_outbox (created_at, message_id) WHERE published_at IS NULL;
