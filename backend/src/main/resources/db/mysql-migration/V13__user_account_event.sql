CREATE TABLE user_account_event (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    user_id BIGINT NOT NULL,
    actor VARCHAR(80) NOT NULL,
    event_type VARCHAR(40) NOT NULL,
    created_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    FOREIGN KEY (user_id) REFERENCES app_user(id)
);
CREATE INDEX idx_user_account_event_user ON user_account_event(user_id, created_at);
