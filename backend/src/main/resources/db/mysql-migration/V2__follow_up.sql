CREATE TABLE opportunity_follow_up (
 id BIGINT AUTO_INCREMENT PRIMARY KEY,
 opportunity_id BIGINT NOT NULL,
 content VARCHAR(2000) NOT NULL,
 next_plan VARCHAR(1000),
 actor VARCHAR(100) NOT NULL,
 created_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
 FOREIGN KEY (opportunity_id) REFERENCES opportunity(id)
);
CREATE INDEX idx_follow_up_opportunity ON opportunity_follow_up(opportunity_id, id);
