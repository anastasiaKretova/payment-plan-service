CREATE TABLE orders
(
    id          UUID           PRIMARY KEY,
    external_id VARCHAR(255)   NOT NULL,
    customer_id VARCHAR(255)   NOT NULL,
    amount      NUMERIC(19, 2) NOT NULL CHECK (amount >= 1.00),
    currency    VARCHAR(3)     NOT NULL,
    status      VARCHAR(32)    NOT NULL CHECK (status IN ('NEW', 'APPROVED', 'EXPIRED')),
    created_at  TIMESTAMPTZ    NOT NULL
);

CREATE TABLE payment_plans
(
    id            UUID        PRIMARY KEY,
    order_id      UUID        NOT NULL REFERENCES orders (id),
    schedule_type VARCHAR(64) NOT NULL,
    status        VARCHAR(32) NOT NULL CHECK (status IN ('DRAFT', 'SELECTED', 'ACTIVE')),

    CONSTRAINT payment_plans_order_schedule_type_unique UNIQUE (order_id, schedule_type)
);

CREATE UNIQUE INDEX payment_plans_one_selected_or_active_per_order_idx
    ON payment_plans (order_id)
    WHERE status IN ('SELECTED', 'ACTIVE');

CREATE TABLE installments
(
    id                      UUID           PRIMARY KEY,
    plan_id                 UUID           NOT NULL REFERENCES payment_plans (id) ON DELETE CASCADE,
    sequence_number         INTEGER        NOT NULL CHECK (sequence_number > 0),
    amount                  NUMERIC(19, 2) NOT NULL CHECK (amount > 0),
    currency                VARCHAR(3)     NOT NULL,
    due_date                DATE           NOT NULL,
    status                  VARCHAR(32)    NOT NULL CHECK (status IN ('SCHEDULED', 'PENDING')),
    external_transaction_id VARCHAR(255),

    CONSTRAINT installments_plan_sequence_unique UNIQUE (plan_id, sequence_number)
);
