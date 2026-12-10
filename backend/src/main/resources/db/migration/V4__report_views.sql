-- V4: Reporting views for order detail and daily revenue trends

CREATE OR REPLACE VIEW v_order_detail AS
SELECT
  o.id AS order_id,
  o.order_no,
  o.user_id,
  u.username,
  u.real_name,
  o.agent_user_id,
  o.original_amount,
  o.discount_rate,
  o.discount_amount,
  o.total_amount,
  o.paid_amount,
  o.status AS order_status,
  o.paid_at,
  o.created_at,
  COUNT(t.id) AS ticket_count
FROM ticket_order o
JOIN sys_user u ON u.id = o.user_id
LEFT JOIN ticket t ON t.order_id = o.id
GROUP BY o.id, o.order_no, o.user_id, u.username, u.real_name, o.agent_user_id,
         o.original_amount, o.discount_rate, o.discount_amount, o.total_amount,
         o.paid_amount, o.status, o.paid_at, o.created_at;
