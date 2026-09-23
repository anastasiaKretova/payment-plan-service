CREATE TABLE orders
(
    id          UUID           PRIMARY KEY,
    customer_id VARCHAR(255)   NOT NULL,
    amount      NUMERIC(19, 2) NOT NULL CHECK (amount >= 1.00),
    currency    VARCHAR(3)     NOT NULL,
    status      VARCHAR(32)    NOT NULL CHECK (status IN ('NEW', 'APPROVED', 'EXPIRED')),
    created_at  TIMESTAMPTZ    NOT NULL
);

CREATE INDEX orders_status_created_at_idx ON orders (status, created_at);
