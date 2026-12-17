ALTER TABLE custom_module ADD COLUMN menu_group VARCHAR(40) NOT NULL DEFAULT '自定义模块';
ALTER TABLE custom_module ADD COLUMN menu_label VARCHAR(40);
UPDATE custom_module SET menu_label=name;
CREATE UNIQUE INDEX uq_module_menu ON custom_module(menu_group,menu_label);
ALTER TABLE custom_submission ADD COLUMN row_version INTEGER NOT NULL DEFAULT 1;
