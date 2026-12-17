ALTER TABLE opportunity ADD COLUMN partner VARCHAR(300);
ALTER TABLE opportunity ADD COLUMN overview VARCHAR(2000);
ALTER TABLE opportunity ADD COLUMN blockers VARCHAR(2000);
ALTER TABLE opportunity ADD COLUMN progress_status VARCHAR(80);
ALTER TABLE opportunity ADD COLUMN generic_project_code VARCHAR(100);
ALTER TABLE opportunity ADD COLUMN closure_status VARCHAR(80);
ALTER TABLE opportunity ADD COLUMN closure_date DATE;
ALTER TABLE opportunity ADD COLUMN closure_summary VARCHAR(2000);
