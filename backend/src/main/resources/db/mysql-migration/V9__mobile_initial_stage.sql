ALTER TABLE opportunity ADD COLUMN mobile_initial BOOLEAN NOT NULL DEFAULT FALSE;
UPDATE opportunity SET mobile_initial = TRUE WHERE code LIKE 'M-%' AND LENGTH(code) = 38 AND version = 0;
