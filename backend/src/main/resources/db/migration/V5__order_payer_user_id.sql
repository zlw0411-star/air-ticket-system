-- V5: Record actual payer user id on ticket_order so agent-paid refunds return to payer
-- and VIP spend attribution stays accurate.

ALTER TABLE ticket_order
  ADD COLUMN payer_user_id BIGINT NULL AFTER agent_user_id;

UPDATE ticket_order
SET payer_user_id = user_id
WHERE payer_user_id IS NULL
  AND status IN ('PAID', 'REFUNDED');
