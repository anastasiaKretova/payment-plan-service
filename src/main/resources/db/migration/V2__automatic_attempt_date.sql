ALTER TABLE payment_sessions
    ADD COLUMN automatic_attempt_date DATE;

UPDATE payment_sessions AS session
SET automatic_attempt_date = CAST(session.created_at AT TIME ZONE 'Europe/Moscow' AS date)
FROM installments AS installment
WHERE installment.id = session.installment_id
  AND installment.sequence_number > 1;

CREATE UNIQUE INDEX payment_sessions_one_automatic_attempt_per_day_idx
    ON payment_sessions (installment_id, automatic_attempt_date)
    WHERE automatic_attempt_date IS NOT NULL;
