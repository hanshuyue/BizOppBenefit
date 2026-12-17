CREATE TABLE user_industry_change (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    user_id BIGINT NOT NULL,
    actor VARCHAR(80) NOT NULL,
    old_industries MEDIUMTEXT NOT NULL,
    new_industries MEDIUMTEXT NOT NULL,
    changed_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    FOREIGN KEY (user_id) REFERENCES app_user(id)
);
CREATE INDEX idx_user_industry_change_user ON user_industry_change(user_id, changed_at);
