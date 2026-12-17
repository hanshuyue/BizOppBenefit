package com.example.opportunity;

import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;
import static org.junit.jupiter.api.Assertions.*;

class AuditIdentityMigrationTest {
 @Test void preservesVerifiedFormerNameAndDoesNotAttributeFailedLogins() {
  var source=new DriverManagerDataSource("jdbc:h2:mem:audit_migration;MODE=MySQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1","sa","");
  var db=new JdbcTemplate(source);
  db.execute("create table app_user(id bigint primary key, username varchar(80))");
  db.execute("create table user_account_event(user_id bigint, actor varchar(80), event_type varchar(40))");
  db.execute("create table operation_log(id bigint primary key,actor varchar(80),action varchar(12),target varchar(200),result_status int)");
  db.update("insert into app_user values(1,'renamed')");
  db.update("insert into user_account_event values(1,'oldname','USERNAME_CHANGED')");
  db.update("insert into user_account_event values(1,'unverified','USERNAME_CHANGED')");
  db.update("insert into operation_log values(1,'oldname','PUT','/api/users/1/rename-and-password',200)");
  db.update("insert into operation_log values(2,'oldname','LOGIN','/api/auth/login',401)");
  db.update("insert into operation_log values(3,'oldname','LOGIN','/api/auth/login',200)");
  new ResourceDatabasePopulator(new ClassPathResource("db/migration/V19__stable_audit_identity.sql")).execute(source);
  assertEquals(1,db.queryForObject("select count(*) from retired_username where username_lower='oldname' and user_id=1",Integer.class));
  assertEquals(0,db.queryForObject("select count(*) from retired_username where username_lower='unverified'",Integer.class));
  assertEquals(1L,db.queryForObject("select actor_user_id from operation_log where id=3",Long.class));
  assertNull(db.queryForObject("select actor_user_id from operation_log where id=2",Long.class));
  assertEquals("oldname",db.queryForObject("select actor from operation_log where id=1",String.class));
 }
}
