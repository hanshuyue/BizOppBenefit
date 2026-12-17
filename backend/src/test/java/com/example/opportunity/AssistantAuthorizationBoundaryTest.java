package com.example.opportunity;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties={"spring.datasource.url=jdbc:h2:mem:assistant_auth_audit;MODE=MySQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1","APP_JWT_SECRET=test-secret-for-integration-tests-at-least-32-bytes","APP_BOOTSTRAP_PASSWORD=testpass123"})
@AutoConfigureMockMvc
class AssistantAuthorizationBoundaryTest {
 @Autowired MockMvc mvc;
 @Autowired ObjectMapper json;
 @Autowired org.springframework.jdbc.core.JdbcTemplate db;
 @MockitoBean ModelService model;
 String login(String username) throws Exception {
  String r=mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(Map.of("username",username,"password","testpass123")))).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
  return "Bearer "+json.readTree(r).get("token").asText();
 }
 @Test void revocationHidesHistoryAndRestorationShowsItAgain() throws Exception {
  String admin=login("admin");
  mvc.perform(post("/api/users").header("Authorization",admin).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(Map.of("username","scope_user","displayName","测试","password","testpass123","role","CLIENT","industries",List.of("教育"))))).andExpect(status().isOk());
  String created=mvc.perform(post("/api/opportunities").header("Authorization",admin).contentType(MediaType.APPLICATION_JSON).content("{\"code\":\"AUTH-AUDIT-001\",\"name\":\"隔离权限样本\",\"industry\":\"教育\"}")).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
  long opportunityId=json.readTree(created).get("id").asLong();
  String user=login("scope_user");
  when(model.chat(anyString(),eq(false))).thenReturn("教育项目的测试内容");
  mvc.perform(post("/api/assistant").header("Authorization",user).contentType(MediaType.APPLICATION_JSON).content("{\"question\":\"查询 AUTH-AUDIT-001\"}")).andExpect(status().isOk()).andExpect(jsonPath("$.reply").value("教育项目的测试内容"));
  String users=mvc.perform(get("/api/users").header("Authorization",admin)).andReturn().getResponse().getContentAsString();
  long userId=0;for(var row:json.readTree(users))if(row.get("username").asText().equals("scope_user"))userId=row.get("id").asLong();
  org.junit.jupiter.api.Assertions.assertTrue(userId>0);
  mvc.perform(put("/api/users/"+userId+"/industries").header("Authorization",admin).contentType(MediaType.APPLICATION_JSON).content("{\"industries\":[\"医疗\"]}")).andExpect(status().isOk());
  mvc.perform(get("/api/opportunities/"+opportunityId).header("Authorization",user)).andExpect(status().isNotFound());
  mvc.perform(post("/api/assistant").header("Authorization",user).contentType(MediaType.APPLICATION_JSON).content("{\"question\":\"查询 AUTH-AUDIT-001\"}")).andExpect(status().isOk()).andExpect(jsonPath("$.count").value(0));
  String hidden=mvc.perform(get("/api/assistant/history").header("Authorization",user)).andExpect(status().isOk()).andExpect(jsonPath("$[0].hidden").value(true)).andReturn().getResponse().getContentAsString();
  org.junit.jupiter.api.Assertions.assertFalse(json.readTree(hidden).get(0).toString().contains("教育项目的测试内容"));
  org.junit.jupiter.api.Assertions.assertFalse(json.readTree(hidden).get(0).toString().contains("AUTH-AUDIT-001"));
  mvc.perform(put("/api/users/"+userId+"/industries").header("Authorization",admin).contentType(MediaType.APPLICATION_JSON).content("{\"industries\":[\"教育\"]}")).andExpect(status().isOk());
  mvc.perform(get("/api/assistant/history").header("Authorization",user)).andExpect(status().isOk()).andExpect(jsonPath("$[0].hidden").value(false)).andExpect(jsonPath("$[0].answer").value("教育项目的测试内容"));
  verify(model,times(1)).chat(anyString(),eq(false));
 }
 @Test void legacyAndChangedIndustryRecordsFailClosed() throws Exception {
  String admin=login("admin");
  mvc.perform(post("/api/users").header("Authorization",admin).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(Map.of("username","legacy_user","displayName","旧记录测试","password","testpass123","role","CLIENT","industries",List.of("教育"))))).andExpect(status().isOk());
  long uid=Objects.requireNonNull(db.queryForObject("select id from app_user where username=?",Long.class,"legacy_user"));
  db.update("insert into assistant_exchange(user_id,question,answer) values(?,?,?)",uid,"旧问题","旧敏感回答");
  String user=login("legacy_user");
  String hidden=mvc.perform(get("/api/assistant/history").header("Authorization",user)).andExpect(status().isOk()).andExpect(jsonPath("$[0].hidden").value(true)).andReturn().getResponse().getContentAsString();
  org.junit.jupiter.api.Assertions.assertFalse(hidden.contains("旧敏感回答"));
  mvc.perform(post("/api/opportunities").header("Authorization",admin).contentType(MediaType.APPLICATION_JSON).content("{\"code\":\"SCOPE-MOVE-1\",\"name\":\"行业变化样本\",\"industry\":\"教育\"}")).andExpect(status().isOk());
  when(model.chat(anyString(),eq(false))).thenReturn("教育行业回答");
  mvc.perform(post("/api/assistant").header("Authorization",user).contentType(MediaType.APPLICATION_JSON).content("{\"question\":\"查询 SCOPE-MOVE-1\"}")).andExpect(status().isOk());
  db.update("update opportunity set industry=? where code=?","医疗","SCOPE-MOVE-1");
  mvc.perform(get("/api/assistant/history").header("Authorization",user)).andExpect(status().isOk()).andExpect(jsonPath("$[1].hidden").value(true));
 }
 @Test void businessAssistantsUseOnlyVisibleRecordsAndPreserveHistoryAccess() throws Exception {
  String admin=login("admin");
  mvc.perform(post("/api/users").header("Authorization",admin).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(Map.of("username","agent_user","displayName","助手测试","password","testpass123","role","CLIENT","industries",List.of("教育"))))).andExpect(status().isOk());
  String created=mvc.perform(post("/api/opportunities").header("Authorization",admin).contentType(MediaType.APPLICATION_JSON).content("{\"code\":\"AGENT-EDU-01\",\"name\":\"教育测试\",\"industry\":\"教育\",\"amount\":1200000}")).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
  long oid=json.readTree(created).get("id").asLong();
  mvc.perform(post("/api/opportunities").header("Authorization",admin).contentType(MediaType.APPLICATION_JSON).content("{\"code\":\"AGENT-MED-01\",\"name\":\"医疗测试\",\"industry\":\"医疗\",\"amount\":5000000}")).andExpect(status().isOk());
  mvc.perform(post("/api/opportunities/"+oid+"/follow-ups").header("Authorization",admin).contentType(MediaType.APPLICATION_JSON).content("{\"content\":\"已沟通需求\",\"nextPlan\":\"准备方案\"}")).andExpect(status().isOk());
  String terminated=mvc.perform(post("/api/opportunities").header("Authorization",admin).contentType(MediaType.APPLICATION_JSON).content("{\"code\":\"AGENT-END-01\",\"name\":\"终止样本\",\"industry\":\"教育\",\"amount\":9000000}")).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
  long terminatedId=json.readTree(terminated).get("id").asLong();
  mvc.perform(put("/api/opportunities/"+terminatedId+"/status").header("Authorization",admin).contentType(MediaType.APPLICATION_JSON).content("{\"status\":\"终止\",\"version\":0}")).andExpect(status().isOk());
  String user=login("agent_user");
  String analysis=mvc.perform(post("/api/assistant").header("Authorization",user).contentType(MediaType.APPLICATION_JSON).content("{\"mode\":\"industry\",\"question\":\"行业分析\"}")).andExpect(status().isOk()).andExpect(jsonPath("$.count").value(2)).andReturn().getResponse().getContentAsString();
  org.junit.jupiter.api.Assertions.assertTrue(analysis.contains("合计 120 万元"));org.junit.jupiter.api.Assertions.assertTrue(analysis.contains("终止 1 项"));org.junit.jupiter.api.Assertions.assertFalse(analysis.contains("医疗"));
  mvc.perform(post("/api/assistant").header("Authorization",user).contentType(MediaType.APPLICATION_JSON).content("{\"mode\":\"completeness\",\"question\":\"AGENT-EDU-01\"}")).andExpect(status().isOk()).andExpect(jsonPath("$.reply").value(org.hamcrest.Matchers.containsString("项目概述")));
  mvc.perform(post("/api/assistant").header("Authorization",user).contentType(MediaType.APPLICATION_JSON).content("{\"mode\":\"completeness\",\"question\":\"AGENT-MED-01\"}")).andExpect(status().isNotFound());
  when(model.chat(anyString(),eq(false))).thenReturn("已沟通需求；下一步准备方案。");
  String summary=mvc.perform(post("/api/assistant").header("Authorization",user).contentType(MediaType.APPLICATION_JSON).content("{\"mode\":\"followup\",\"question\":\"AGENT-EDU-01\"}")).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
  long exchangeId=json.readTree(summary).get("id").asLong();
  mvc.perform(put("/api/assistant/history/"+exchangeId).header("Authorization",user).contentType(MediaType.APPLICATION_JSON).content("{\"answer\":\"人工修改的跟进摘要\"}")).andExpect(status().isOk());
  mvc.perform(get("/api/assistant/history").header("Authorization",user)).andExpect(status().isOk()).andExpect(jsonPath("$[2].answer").value("人工修改的跟进摘要"));
  long uid=Objects.requireNonNull(db.queryForObject("select id from app_user where username=?",Long.class,"agent_user"));
  mvc.perform(put("/api/users/"+uid+"/industries").header("Authorization",admin).contentType(MediaType.APPLICATION_JSON).content("{\"industries\":[\"医疗\"]}")).andExpect(status().isOk());
  mvc.perform(put("/api/assistant/history/"+exchangeId).header("Authorization",user).contentType(MediaType.APPLICATION_JSON).content("{\"answer\":\"越权修改\"}")).andExpect(status().isForbidden());
  mvc.perform(get("/api/assistant/history").header("Authorization",user)).andExpect(status().isOk()).andExpect(jsonPath("$[0].hidden").value(true)).andExpect(jsonPath("$[2].hidden").value(true));
 }
}
