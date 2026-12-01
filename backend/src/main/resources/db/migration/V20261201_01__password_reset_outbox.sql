-- Aplicar una sola vez sobre una base existente; no elimina ni modifica usuarios.
ALTER TABLE password_reset_tokens
    ADD COLUMN usado BOOLEAN NOT NULL DEFAULT FALSE,
    ADD INDEX idx_reset_activo (usuario_id, usado, expira_en);

CREATE TABLE IF NOT EXISTS email_outbox (
  id BIGINT PRIMARY KEY AUTO_INCREMENT,
  recipient VARCHAR(254) NOT NULL,
  subject VARCHAR(200) NOT NULL,
  html_body MEDIUMBLOB NOT NULL,
  status VARCHAR(20) NOT NULL DEFAULT 'PENDING',
  attempts INT NOT NULL DEFAULT 0,
  next_attempt_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  expires_at DATETIME NOT NULL,
  sent_at DATETIME NULL,
  claimed_by CHAR(36) NULL,
  locked_until DATETIME NULL,
  INDEX idx_outbox_due (status, next_attempt_at, id),
  INDEX idx_outbox_lock (status, locked_until),
  CONSTRAINT chk_outbox_status CHECK (status IN ('PENDING','PROCESSING','SENT','FAILED'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS password_reset_rate_limits (
  scope VARCHAR(10) NOT NULL,
  subject_hash CHAR(64) NOT NULL,
  window_started DATETIME NOT NULL,
  attempts INT NOT NULL DEFAULT 0,
  PRIMARY KEY (scope, subject_hash),
  INDEX idx_reset_rate_window (window_started)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;
