ALTER TABLE opportunity ADD COLUMN origin_import_id VARCHAR(36);
CREATE INDEX idx_opportunity_origin_import ON opportunity(origin_import_id);
CREATE TABLE opportunity_import_member (
 id BIGINT AUTO_INCREMENT PRIMARY KEY,
 task_id VARCHAR(36) NOT NULL,
 opportunity_id BIGINT NOT NULL,
 source_row_id VARCHAR(36) NOT NULL,
 source_status VARCHAR(80) NOT NULL DEFAULT '',
 source_industry VARCHAR(100) NOT NULL DEFAULT '',
 source_city VARCHAR(100) NOT NULL DEFAULT '',
 source_owner VARCHAR(100) NOT NULL DEFAULT '',
 UNIQUE(task_id,opportunity_id),
 FOREIGN KEY(task_id) REFERENCES opportunity_import(id),
 FOREIGN KEY(opportunity_id) REFERENCES opportunity(id)
);
CREATE INDEX idx_import_member_opportunity ON opportunity_import_member(opportunity_id,id);
