CREATE TABLE user_role_change (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    user_id BIGINT NOT NULL,
    actor VARCHAR(80) NOT NULL,
    old_role VARCHAR(30) NOT NULL,
    new_role VARCHAR(30) NOT NULL,
    changed_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    FOREIGN KEY (user_id) REFERENCES app_user(id)
);
CREATE INDEX idx_user_role_change_user ON user_role_change(user_id, changed_at);
