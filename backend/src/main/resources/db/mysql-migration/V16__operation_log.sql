CREATE TABLE operation_log (
 id BIGINT AUTO_INCREMENT PRIMARY KEY,
 actor VARCHAR(80) NOT NULL,
 action VARCHAR(12) NOT NULL,
 target VARCHAR(200) NOT NULL,
 result_status INT NOT NULL,
 created_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6)
);
CREATE INDEX idx_operation_log_actor_time ON operation_log(actor, created_at);
