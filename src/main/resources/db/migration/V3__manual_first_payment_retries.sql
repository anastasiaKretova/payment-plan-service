-- Earlier workers consumed the expiry task even when no checkout redirect was recorded.
INSERT INTO order_expiration_tasks (order_id, execute_at)
SELECT orders.id, orders.created_at + INTERVAL '30 minutes'
FROM payment_sessions AS session
JOIN installments AS installment ON installment.id = session.installment_id
JOIN payment_plans AS plan ON plan.id = installment.plan_id
JOIN orders ON orders.id = plan.order_id
WHERE orders.status = 'NEW'
  AND session.status = 'CREATED'
  AND session.automatic_attempt_date IS NULL
ON CONFLICT (order_id) DO NOTHING;

DROP INDEX payment_sessions_reconciliation_idx;
CREATE INDEX payment_sessions_reconciliation_idx
    ON payment_sessions (created_at, id)
    WHERE status = 'PENDING' OR (status = 'CREATED' AND automatic_attempt_date IS NOT NULL);
