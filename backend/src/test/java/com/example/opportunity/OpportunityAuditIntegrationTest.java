package com.example.opportunity;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties={"spring.datasource.url=${AUDIT_TEST_JDBC_URL:jdbc:h2:mem:audit_test;MODE=MySQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1}","spring.datasource.username=${AUDIT_TEST_USER:sa}","spring.datasource.password=${AUDIT_TEST_PASSWORD:}","spring.flyway.locations=${AUDIT_TEST_FLYWAY:classpath:db/migration}","APP_JWT_SECRET=test-secret-for-integration-tests-at-least-32-bytes","APP_BOOTSTRAP_PASSWORD=testpass123"})
@AutoConfigureMockMvc
class OpportunityAuditIntegrationTest {
 @Autowired MockMvc mvc; @Autowired ObjectMapper json; @Autowired JdbcTemplate db;
 @Test void unknownAccountIsRateLimited() throws Exception {
  String name="absent_"+java.util.UUID.randomUUID().toString().replace("-","");
  String input=json.writeValueAsString(java.util.Map.of("username",name,"password","incorrect-password"));
  for(int i=0;i<5;i++)mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON).content(input)).andExpect(status().isUnauthorized());
  mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON).content(input)).andExpect(status().isTooManyRequests());
  assertEquals(1,db.queryForObject("select count(*) from operation_log where actor=? and action='LOGIN' and result_status=429",Integer.class,name));
 }
 @Test void successfulLoginClearsFailures() throws Exception {
  String name="rate_"+java.util.UUID.randomUUID().toString().replace("-","");
  String hash=new org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder().encode("testpass123");
  db.update("insert into app_user(username,display_name,password_hash,role,enabled) values(?,?,?,?,?)",name,"rate test",hash,"CLIENT",true);
  String invalid=json.writeValueAsString(java.util.Map.of("username",name,"password","incorrect-password"));
  String valid=json.writeValueAsString(java.util.Map.of("username",name,"password","testpass123"));
  for(int round=0;round<2;round++){
   for(int i=0;i<4;i++)mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON).content(invalid)).andExpect(status().isUnauthorized());
   mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON).content(valid)).andExpect(status().isOk());
  }
 }
 @Test void writeAndAuditCommitTogether() throws Exception {
  String response=mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON).content("{\"username\":\"admin\",\"password\":\"testpass123\"}")).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
  String token="Bearer "+json.readTree(response).get("token").asText();
  String code="AUDIT-"+java.util.UUID.randomUUID();
  String partner="AUDIT-PARTNER-"+java.util.UUID.randomUUID();
  String account="audit_"+java.util.UUID.randomUUID().toString().replace("-","");
  String accountBody=json.writeValueAsString(java.util.Map.of("username",account,"displayName","test","password","testpass123","role","CLIENT","industries",java.util.List.of("education")));
  String body=json.writeValueAsString(java.util.Map.of("code",code,"name","audit test","industry","education"));
  db.update("update app_user set avatar=? where username=?","test-avatar","admin");
  int sessions=db.queryForObject("select count(*) from login_session",Integer.class);
  db.execute("alter table operation_log rename to operation_log_unavailable");
  try {
   assertThrows(Exception.class,()->mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON).content("{\"username\":\"admin\",\"password\":\"testpass123\"}")).andReturn());
   assertEquals(sessions,db.queryForObject("select count(*) from login_session",Integer.class));
   assertThrows(Exception.class,()->mvc.perform(delete("/api/auth/avatar").header("Authorization",token)).andReturn());
   assertEquals("test-avatar",db.queryForObject("select avatar from app_user where username='admin'",String.class));
   assertThrows(Exception.class,()->mvc.perform(post("/api/auth/logout").header("Authorization",token)).andReturn());
   assertEquals(sessions,db.queryForObject("select count(*) from login_session",Integer.class));
   assertThrows(Exception.class,()->mvc.perform(post("/api/opportunities").header("Authorization",token).contentType(MediaType.APPLICATION_JSON).content(body)).andReturn());
   assertEquals(0,db.queryForObject("select count(*) from opportunity where code=?",Integer.class,code));
   assertThrows(Exception.class,()->mvc.perform(multipart("/api/solutions").param("code",code).param("name","test").param("category","项目").param("industry","教育").header("Authorization",token)).andReturn());
   assertEquals(0,db.queryForObject("select count(*) from solution where code=?",Integer.class,code));
   String partnerBody=json.writeValueAsString(java.util.Map.of("partnerName",partner));
   assertThrows(Exception.class,()->mvc.perform(post("/api/ecosystem").header("Authorization",token).contentType(MediaType.APPLICATION_JSON).content(partnerBody)).andReturn());
   assertEquals(0,db.queryForObject("select count(*) from ecosystem_partner where partner_name=?",Integer.class,partner));
   assertThrows(Exception.class,()->mvc.perform(post("/api/users").header("Authorization",token).contentType(MediaType.APPLICATION_JSON).content(accountBody)).andReturn());
   assertEquals(0,db.queryForObject("select count(*) from app_user where username=?",Integer.class,account));
  } finally { db.execute("alter table operation_log_unavailable rename to operation_log"); }
  mvc.perform(post("/api/opportunities").header("Authorization",token).contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isOk());
  assertEquals(1,db.queryForObject("select count(*) from operation_log where actor=? and action=? and target=?",Integer.class,"admin","POST","/api/opportunities"));
  mvc.perform(multipart("/api/solutions").param("code",code).param("name","test").param("category","项目").param("industry","教育").header("Authorization",token)).andExpect(status().isOk());
  mvc.perform(post("/api/ecosystem").header("Authorization",token).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(java.util.Map.of("partnerName",partner)))).andExpect(status().isOk());
  assertEquals(1,db.queryForObject("select count(*) from operation_log where actor=? and action=? and target=?",Integer.class,"admin","POST","/api/solutions"));
  assertEquals(1,db.queryForObject("select count(*) from operation_log where actor=? and action=? and target=?",Integer.class,"admin","POST","/api/ecosystem"));
  mvc.perform(post("/api/users").header("Authorization",token).contentType(MediaType.APPLICATION_JSON).content(accountBody)).andExpect(status().isOk());
  assertEquals(1,db.queryForObject("select count(*) from operation_log where actor=? and action=? and target=?",Integer.class,"admin","POST","/api/users"));
 }
}
