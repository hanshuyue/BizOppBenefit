CREATE TABLE opportunity_import (
 id VARCHAR(36) PRIMARY KEY,
 owner_user_id BIGINT NOT NULL,
 filename VARCHAR(240) NOT NULL,
 file_hash VARCHAR(64) NOT NULL,
 file_bytes LONGBLOB NOT NULL,
 draft_json LONGTEXT NOT NULL,
 revision INT NOT NULL DEFAULT 0,
 created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
 updated_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
 FOREIGN KEY (owner_user_id) REFERENCES app_user(id)
);
CREATE INDEX idx_opportunity_import_owner ON opportunity_import(owner_user_id, updated_at);
