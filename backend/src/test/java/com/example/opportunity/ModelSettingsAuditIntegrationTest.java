package com.example.opportunity;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.test.web.servlet.MockMvc;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties={"spring.datasource.url=jdbc:h2:mem:model_audit_test;MODE=MySQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1","APP_JWT_SECRET=test-secret-for-integration-tests-at-least-32-bytes","APP_BOOTSTRAP_PASSWORD=testpass123","MODEL_CONFIG_PATH=./target/model-audit-test.properties"})
@org.springframework.test.context.TestExecutionListeners({org.springframework.test.context.web.ServletTestExecutionListener.class,org.springframework.test.context.support.DependencyInjectionTestExecutionListener.class})
@AutoConfigureMockMvc
class ModelSettingsAuditIntegrationTest {
 @Autowired JdbcTemplate db;
 @Autowired ObjectMapper json;
 @Autowired MockMvc mvc;
 @Test void httpRequestCreatesOnlyOneAuditEntry() throws Exception {
  String response=mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON).content("{\"username\":\"admin\",\"password\":\"testpass123\"}")).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
  String token="Bearer "+json.readTree(response).get("token").asText();
  mvc.perform(put("/api/model-settings").header("Authorization",token).contentType(MediaType.APPLICATION_JSON).content("{\"baseUrl\":\"https://api.example.com\",\"model\":\"test-model\",\"apiKey\":\"synthetic-key\"}")).andExpect(status().isOk());
  assertEquals(1,db.queryForObject("select count(*) from operation_log where actor=? and target=? and result_status=200",Integer.class,"admin","/api/model-settings"));
  String catalog="{\"activeModelId\":\"second\",\"models\":[{\"id\":\"default\",\"name\":\"Original\",\"baseUrl\":\"https://api.example.com\",\"model\":\"first\",\"apiKey\":\"\"},{\"id\":\"second\",\"name\":\"Second\",\"baseUrl\":\"https://other.example.com/v1\",\"model\":\"second\",\"apiKey\":\"second-secret\"}]}";
  mvc.perform(put("/api/model-settings").header("Authorization",token).contentType(MediaType.APPLICATION_JSON).content(catalog)).andExpect(status().isOk());
  String settings=mvc.perform(get("/api/model-settings").header("Authorization",token)).andExpect(status().isOk()).andExpect(jsonPath("$.activeModelId").value("second")).andExpect(jsonPath("$.models.length()").value(2)).andExpect(jsonPath("$.model").value("second")).andReturn().getResponse().getContentAsString();
  assertFalse(settings.contains("synthetic-key"));assertFalse(settings.contains("second-secret"));

 }
 @Test void recordsIntentAndPreservesUncertainOutcome(@TempDir Path dir) throws Exception {
  var auth=new UsernamePasswordAuthenticationToken("audit-model-user",null,List.of(new SimpleGrantedAuthority("ROLE_ADMIN")));
  Path config=dir.resolve("settings.properties");
  var service=new ModelService(json,config.toString(),"https://api.example.com","old-model","old-key");
  var controller=new ModelSettingsController(service,db);
  var valid=new ModelSettingsController.Input("https://api.example.com","new-model","test-secret");
  controller.put(auth,valid,new MockHttpServletRequest());
  assertEquals(200,db.queryForObject("select result_status from operation_log where actor=? order by id desc limit 1",Integer.class,auth.getName()));
  assertTrue(Files.exists(config));
  assertThrows(ResponseStatusException.class,()->controller.put(auth,new ModelSettingsController.Input("http://localhost","bad",""),new MockHttpServletRequest()));
  assertEquals(400,db.queryForObject("select result_status from operation_log where actor=? order by id desc limit 1",Integer.class,auth.getName()));
  byte[] before=Files.readAllBytes(config);
  db.execute("alter table operation_log rename to operation_log_unavailable");
  try {
   assertThrows(RuntimeException.class,()->controller.put(auth,new ModelSettingsController.Input("https://api.example.com","not-written",""),new MockHttpServletRequest()));
   assertArrayEquals(before,Files.readAllBytes(config));
  } finally { db.execute("alter table operation_log_unavailable rename to operation_log"); }
  JdbcTemplate failing=new JdbcTemplate(db.getDataSource()) {
   @Override public int update(String sql,Object... args) {
    if(sql.startsWith("update operation_log set result_status"))throw new DataAccessResourceFailureException("synthetic failure");
    return super.update(sql,args);
   }
  };
  var uncertain=new ModelSettingsController(service,failing);
  var error=assertThrows(ResponseStatusException.class,()->uncertain.put(auth,new ModelSettingsController.Input("https://api.example.com","saved-but-uncertain",""),new MockHttpServletRequest()));
  assertEquals(503,error.getStatusCode().value());
  assertEquals("saved-but-uncertain",service.get().model());
  assertEquals(102,db.queryForObject("select result_status from operation_log where actor=? order by id desc limit 1",Integer.class,auth.getName()));
  assertEquals(0,db.queryForObject("select count(*) from operation_log where actor=? and target like ?",Integer.class,auth.getName(),"%test-secret%"));
 }
}
