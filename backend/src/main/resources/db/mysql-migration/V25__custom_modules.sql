CREATE TABLE custom_module (
 id CHAR(36) PRIMARY KEY,
 name VARCHAR(40) NOT NULL UNIQUE,
 fields_json TEXT NOT NULL,
 created_by BIGINT NOT NULL REFERENCES app_user(id),
 created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP NOT NULL
);
CREATE TABLE custom_submission (
 id CHAR(36) PRIMARY KEY,
 module_id CHAR(36) NOT NULL,
 owner_id BIGINT NOT NULL,
 answers_json LONGTEXT NOT NULL,
 created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP NOT NULL,
 FOREIGN KEY (module_id) REFERENCES custom_module(id),
 FOREIGN KEY (owner_id) REFERENCES app_user(id)
);
CREATE INDEX idx_submission_owner ON custom_submission(module_id,owner_id,created_at);
CREATE INDEX idx_submission_time ON custom_submission(module_id,created_at);
