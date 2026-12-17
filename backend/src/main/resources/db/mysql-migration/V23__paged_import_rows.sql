ALTER TABLE opportunity_import ADD COLUMN rows_migrated BOOLEAN NOT NULL DEFAULT FALSE;
CREATE TABLE opportunity_import_row (
 task_id VARCHAR(36) NOT NULL,
 row_id VARCHAR(36) NOT NULL,
 ordinal INT NOT NULL,
 row_json LONGTEXT NOT NULL,
 record_state VARCHAR(16) NOT NULL,
 code VARCHAR(80) NOT NULL,
 name VARCHAR(200) NOT NULL,
 action VARCHAR(16) NOT NULL,
 warning_count INT NOT NULL,
 duplicate_flag BOOLEAN NOT NULL,
 imported_id BIGINT,
 PRIMARY KEY(task_id,row_id),
 FOREIGN KEY(task_id) REFERENCES opportunity_import(id)
);
CREATE INDEX idx_import_row_page ON opportunity_import_row(task_id,ordinal);
CREATE INDEX idx_import_row_state ON opportunity_import_row(task_id,record_state,ordinal);
