CREATE TABLE custom_module_group (
 created_by BIGINT NOT NULL,
 title VARCHAR(40) NOT NULL,
 PRIMARY KEY (created_by,title),
 FOREIGN KEY (created_by) REFERENCES app_user(id)
);
INSERT INTO custom_module_group(created_by,title)
 SELECT DISTINCT created_by,menu_group FROM custom_module
 WHERE menu_group NOT IN ('商机管理','解决方案库','项目工具');
