-- V3: VIP membership levels, airline wallet & ledger, end-to-end idempotency, agent role

CREATE TABLE IF NOT EXISTS vip_level (
  id BIGINT PRIMARY KEY AUTO_INCREMENT,
  code VARCHAR(20) NOT NULL UNIQUE,
  name VARCHAR(40) NOT NULL,
  discount_rate DECIMAL(4,2) NOT NULL DEFAULT 1.00,
  min_spend DECIMAL(12,2) NOT NULL DEFAULT 0.00,
  enabled TINYINT(1) NOT NULL DEFAULT 1,
  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  CONSTRAINT ck_vip_discount CHECK (discount_rate > 0 AND discount_rate <= 1.00),
  CONSTRAINT ck_vip_min_spend CHECK (min_spend >= 0)
);

INSERT IGNORE INTO vip_level (code, name, discount_rate, min_spend, enabled) VALUES
  ('NORMAL',   '普通会员', 1.00, 0.00,     1),
  ('SILVER',   '银卡会员', 0.95, 2000.00,  1),
  ('GOLD',     '金卡会员', 0.90, 5000.00,  1),
  ('PLATINUM', '白金会员', 0.85, 12000.00, 1);

-- Extend sys_user role constraint to include AGENT and link vip_level_id
ALTER TABLE sys_user DROP CHECK ck_user_role;
ALTER TABLE sys_user ADD CONSTRAINT ck_user_role CHECK (role IN ('ADMIN', 'AGENT', 'PASSENGER'));
ALTER TABLE sys_user ADD COLUMN vip_level_id BIGINT NULL AFTER role;
ALTER TABLE sys_user ADD CONSTRAINT fk_user_vip_level FOREIGN KEY (vip_level_id) REFERENCES vip_level(id);

UPDATE sys_user
SET vip_level_id = (SELECT id FROM vip_level WHERE code = 'NORMAL' LIMIT 1)
WHERE vip_level_id IS NULL;

-- User airline wallet (1:1 with sys_user)
CREATE TABLE IF NOT EXISTS user_wallet (
  user_id BIGINT PRIMARY KEY,
  balance DECIMAL(12,2) NOT NULL DEFAULT 0.00,
  total_spent DECIMAL(12,2) NOT NULL DEFAULT 0.00,
  version INT NOT NULL DEFAULT 0,
  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  CONSTRAINT ck_wallet_balance CHECK (balance >= 0),
  CONSTRAINT ck_wallet_total_spent CHECK (total_spent >= 0),
  CONSTRAINT fk_wallet_user FOREIGN KEY (user_id) REFERENCES sys_user(id)
);

-- Immutable financial transaction ledger
CREATE TABLE IF NOT EXISTS wallet_transaction (
  id BIGINT PRIMARY KEY AUTO_INCREMENT,
  operation_id CHAR(36) NOT NULL UNIQUE,
  user_id BIGINT NOT NULL,
  order_id BIGINT NULL,
  biz_type VARCHAR(30) NOT NULL,
  amount DECIMAL(12,2) NOT NULL,
  balance_after DECIMAL(12,2) NOT NULL,
  remark VARCHAR(255) NULL,
  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  CONSTRAINT ck_wallet_tx_type CHECK (biz_type IN ('RECHARGE', 'TICKET_PAY', 'RESCHEDULE_PAY', 'RESCHEDULE_REFUND', 'TICKET_REFUND')),
  CONSTRAINT ck_wallet_tx_amount CHECK (amount > 0),
  CONSTRAINT ck_wallet_tx_balance CHECK (balance_after >= 0),
  CONSTRAINT fk_wallet_tx_user FOREIGN KEY (user_id) REFERENCES sys_user(id),
  INDEX idx_wallet_tx_user_created (user_id, created_at),
  INDEX idx_wallet_tx_order (order_id)
);

-- End-to-end idempotency record
CREATE TABLE IF NOT EXISTS idempotency_record (
  id BIGINT PRIMARY KEY AUTO_INCREMENT,
  user_id BIGINT NOT NULL,
  biz_type VARCHAR(40) NOT NULL,
  operation_id VARCHAR(64) NOT NULL,
  status VARCHAR(20) NOT NULL DEFAULT 'PROCESSING',
  response_json MEDIUMTEXT NULL,
  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  CONSTRAINT ck_idem_status CHECK (status IN ('PROCESSING', 'COMPLETED')),
  UNIQUE KEY uk_idem_user_biz_op (user_id, biz_type, operation_id),
  INDEX idx_idem_created (created_at)
);

-- Order discount snapshot and agent attribution
ALTER TABLE ticket_order
  ADD COLUMN original_amount DECIMAL(12,2) NULL AFTER user_id,
  ADD COLUMN discount_rate DECIMAL(4,2) NOT NULL DEFAULT 1.00 AFTER original_amount,
  ADD COLUMN discount_amount DECIMAL(12,2) NOT NULL DEFAULT 0.00 AFTER discount_rate,
  ADD COLUMN agent_user_id BIGINT NULL AFTER user_id;

UPDATE ticket_order SET original_amount = total_amount WHERE original_amount IS NULL;
ALTER TABLE ticket_order MODIFY COLUMN original_amount DECIMAL(12,2) NOT NULL;
ALTER TABLE ticket_order MODIFY COLUMN total_amount DECIMAL(12,2) NOT NULL;
ALTER TABLE ticket_order MODIFY COLUMN paid_amount DECIMAL(12,2) NOT NULL DEFAULT 0.00;
