CREATE TABLE assistant_exchange (
 id BIGINT AUTO_INCREMENT PRIMARY KEY,
 user_id BIGINT NOT NULL,
 question VARCHAR(1000) NOT NULL,
 answer TEXT NOT NULL,
 created_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
 CONSTRAINT fk_assistant_exchange_user FOREIGN KEY (user_id) REFERENCES app_user(id)
);
CREATE INDEX idx_assistant_exchange_user ON assistant_exchange(user_id, id);
