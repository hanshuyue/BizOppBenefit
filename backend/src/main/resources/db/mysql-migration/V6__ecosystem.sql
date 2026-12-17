CREATE TABLE ecosystem_partner (
 id BIGINT AUTO_INCREMENT PRIMARY KEY,
 source_number VARCHAR(50), library_level VARCHAR(100), partner_name VARCHAR(300) NOT NULL,
 industry VARCHAR(100), scene VARCHAR(1000), contact_name VARCHAR(100), contact_phone VARCHAR(100),
 created_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6), updated_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
 version INT NOT NULL DEFAULT 0
);
CREATE TABLE ecosystem_import (source_key VARCHAR(100) PRIMARY KEY, imported_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6));
CREATE INDEX idx_ecosystem_industry ON ecosystem_partner(industry);
