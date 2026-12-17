CREATE TABLE app_user (
 id BIGINT AUTO_INCREMENT PRIMARY KEY,
 username VARCHAR(80) NOT NULL UNIQUE,
 display_name VARCHAR(100) NOT NULL,
 password_hash VARCHAR(100) NOT NULL,
 role VARCHAR(30) NOT NULL,
 enabled BOOLEAN NOT NULL DEFAULT TRUE
);
CREATE TABLE user_industry (
 user_id BIGINT NOT NULL,
 industry VARCHAR(40) NOT NULL,
 PRIMARY KEY(user_id, industry),
 FOREIGN KEY(user_id) REFERENCES app_user(id)
);
CREATE TABLE login_session (
 id VARCHAR(36) PRIMARY KEY,
 user_id BIGINT NOT NULL,
 expires_at TIMESTAMP(6) NOT NULL,
 FOREIGN KEY(user_id) REFERENCES app_user(id)
);
