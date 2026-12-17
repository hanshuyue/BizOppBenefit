ALTER TABLE opportunity ADD COLUMN category VARCHAR(80);
ALTER TABLE opportunity ADD COLUMN purchase_method VARCHAR(40);
ALTER TABLE opportunity ADD COLUMN tender_date DATE;
ALTER TABLE opportunity ADD COLUMN funding_source VARCHAR(40);
ALTER TABLE opportunity ADD COLUMN competitor VARCHAR(1000);
ALTER TABLE opportunity ADD COLUMN budget_score VARCHAR(100);
ALTER TABLE opportunity ADD COLUMN relationship_score VARCHAR(100);
ALTER TABLE opportunity ADD COLUMN urgency_score VARCHAR(100);
