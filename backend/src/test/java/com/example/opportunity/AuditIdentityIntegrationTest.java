package com.example.opportunity;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.Map;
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

@SpringBootTest(properties={"spring.datasource.url=jdbc:h2:mem:audit_identity;MODE=MySQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1","APP_JWT_SECRET=test-secret-for-integration-tests-at-least-32-bytes","APP_BOOTSTRAP_PASSWORD=testpass123"})
@AutoConfigureMockMvc
class AuditIdentityIntegrationTest {
 @Autowired MockMvc mvc; @Autowired JdbcTemplate db; @Autowired ObjectMapper json;
 @Test void retiredNamesCannotBeReusedAndAuthenticatedActionsHaveStableIdentity() throws Exception {
  long id=db.queryForObject("select id from app_user where username='admin'",Long.class);
  db.update("insert into retired_username(username_lower,user_id) values(?,?)","former_name",id);
  db.update("insert into retired_username(username_lower,user_id) values(?,?)","13911112222",id);
  String result=mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON).content("{\"username\":\"admin\",\"password\":\"testpass123\"}")).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
  String token="Bearer "+json.readTree(result).get("token").asText();
  mvc.perform(post("/api/users").header("Authorization",token).contentType(MediaType.APPLICATION_JSON).content("{\"username\":\"FORMER_NAME\",\"displayName\":\"测试\",\"password\":\"testpass123\",\"role\":\"ADMIN\"}")).andExpect(status().isConflict());
  mvc.perform(post("/api/auth/register").contentType(MediaType.APPLICATION_JSON).content("{\"username\":\"13911112222\",\"displayName\":\"测试\",\"password\":\"testpass123\",\"role\":\"CLIENT\",\"industries\":[\"教育\"]}")).andExpect(status().isConflict());
  mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON).content("{\"username\":\"admin\",\"password\":\"wrong-password\"}")).andExpect(status().isUnauthorized());
  assertEquals(id,db.queryForObject("select actor_user_id from operation_log where actor='admin' and action='LOGIN' and result_status=200 order by id desc limit 1",Long.class));
  assertNull(db.queryForObject("select actor_user_id from operation_log where actor='admin' and action='LOGIN' and result_status=401 order by id desc limit 1",Long.class));
  mvc.perform(get("/api/operation-logs").header("Authorization",token)).andExpect(status().isOk()).andExpect(jsonPath("$[1].actor_user_id").value(id));
 }
}

