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

CREATE TABLE order_expiration_tasks
(
    order_id   UUID        PRIMARY KEY REFERENCES orders (id) ON DELETE CASCADE,
    execute_at TIMESTAMPTZ NOT NULL
);

CREATE INDEX order_expiration_tasks_execute_at_idx
    ON order_expiration_tasks (execute_at);

CREATE TABLE payment_plans
(
    id                UUID         PRIMARY KEY,
    order_id          UUID         NOT NULL REFERENCES orders (id),
    schedule_type     VARCHAR(64)  NOT NULL,
    status            VARCHAR(32)  NOT NULL CHECK (status IN ('DRAFT', 'SELECTED', 'ACTIVE', 'COMPLETED', 'REJECTED')),
    payment_method_id VARCHAR(255),

    CONSTRAINT payment_plans_order_schedule_type_unique UNIQUE (order_id, schedule_type)
);

CREATE UNIQUE INDEX payment_plans_one_chosen_per_order_idx
    ON payment_plans (order_id)
    WHERE status IN ('SELECTED', 'ACTIVE', 'COMPLETED');

CREATE TABLE installments
(
    id              UUID           PRIMARY KEY,
    plan_id         UUID           NOT NULL REFERENCES payment_plans (id) ON DELETE CASCADE,
    sequence_number INTEGER        NOT NULL CHECK (sequence_number > 0),
    amount          NUMERIC(19, 2) NOT NULL CHECK (amount > 0),
    currency        VARCHAR(3)     NOT NULL,
    due_date        DATE           NOT NULL,
    status          VARCHAR(32)    NOT NULL CHECK (status IN ('SCHEDULED', 'OVERDUE', 'PAID')),

    CONSTRAINT installments_plan_sequence_unique UNIQUE (plan_id, sequence_number)
);

CREATE TABLE payment_sessions
(
    id                      UUID         PRIMARY KEY,
    installment_id          UUID         NOT NULL REFERENCES installments (id),
    external_transaction_id VARCHAR(255),
    status                  VARCHAR(32)  NOT NULL CHECK (status IN ('CREATED', 'PENDING', 'DECLINED', 'SUCCEEDED')),
    created_at              TIMESTAMPTZ  NOT NULL,
    completed_at            TIMESTAMPTZ
);

CREATE UNIQUE INDEX payment_sessions_one_in_progress_per_installment_idx
    ON payment_sessions (installment_id)
    WHERE status IN ('CREATED', 'PENDING');

CREATE UNIQUE INDEX payment_sessions_external_transaction_id_unique_idx
    ON payment_sessions (external_transaction_id)
    WHERE external_transaction_id IS NOT NULL;

CREATE INDEX payment_sessions_reconciliation_idx
    ON payment_sessions (created_at, id)
    WHERE status IN ('CREATED', 'PENDING');

CREATE INDEX installments_due_collection_idx
    ON installments (due_date, id)
    WHERE sequence_number > 1 AND status IN ('SCHEDULED', 'OVERDUE');

CREATE INDEX payment_sessions_installment_attempt_idx
    ON payment_sessions (installment_id, created_at);

CREATE INDEX payment_sessions_installment_decline_idx
    ON payment_sessions (installment_id, completed_at)
    WHERE status = 'DECLINED';
