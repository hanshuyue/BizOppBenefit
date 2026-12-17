package com.example.opportunity;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest(properties={"spring.datasource.url=jdbc:h2:mem:assistant_deep_retest;MODE=MySQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1","APP_JWT_SECRET=test-secret-for-integration-tests-at-least-32-bytes","APP_BOOTSTRAP_PASSWORD=testpass123"})
@AutoConfigureMockMvc
class AssistantDeepRetestTest {
 @Autowired MockMvc mvc; @Autowired ObjectMapper json; @Autowired JdbcTemplate db;
 @MockitoBean ModelService model;
 private String login(String username) throws Exception {
  String body=json.writeValueAsString(Map.of("username",username,"password","testpass123"));
  var response=mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isOk()).andReturn().getResponse().getContentAsString(java.nio.charset.StandardCharsets.UTF_8);
  return "Bearer "+json.readTree(response).path("token").asText();
 }
 private void createUser(String admin,String username,List<String> industries) throws Exception {
  var body=json.writeValueAsString(Map.of("username",username,"displayName","测试账号","password","testpass123","role","CLIENT","industries",industries));
  mvc.perform(post("/api/users").header("Authorization",admin).contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isOk());
 }
 private long uid(String username){return Objects.requireNonNull(db.queryForObject("select id from app_user where username=?",Long.class,username));}
 private long createOpportunity(String admin,String code,String industry) throws Exception {
  String body=json.writeValueAsString(Map.of("code",code,"name","虚构项目"+code,"industry",industry));
  var response=mvc.perform(post("/api/opportunities").header("Authorization",admin).contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isOk()).andReturn().getResponse().getContentAsString(java.nio.charset.StandardCharsets.UTF_8);
  return json.readTree(response).path("id").asLong();
 }
 @Test void mixedHistoryHidesAfterAnySourceRevocationOrDeletion() throws Exception {
  String admin=login("admin");createUser(admin,"scope_both",List.of("教育","医疗"));String user=login("scope_both");
  long first=createOpportunity(admin,"DEEP-EDU-X","教育"), second=createOpportunity(admin,"DEEP-MED-Y","医疗");
  when(model.chat(anyString(),eq(false))).thenReturn("两条虚构商机的摘要");
  String question=json.writeValueAsString(Map.of("question","比较 DEEP-EDU-X 和 DEEP-MED-Y"));
  mvc.perform(post("/api/assistant").header("Authorization",user).contentType(MediaType.APPLICATION_JSON).content(question)).andExpect(status().isOk()).andExpect(jsonPath("$.count").value(2));
  long id=uid("scope_both");
  mvc.perform(put("/api/users/"+id+"/industries").header("Authorization",admin).contentType(MediaType.APPLICATION_JSON).content("{\"industries\":[\"教育\"]}")).andExpect(status().isOk());
  mvc.perform(get("/api/assistant/history").header("Authorization",user)).andExpect(status().isOk()).andExpect(jsonPath("$[0].hidden").value(true));
  mvc.perform(put("/api/users/"+id+"/industries").header("Authorization",admin).contentType(MediaType.APPLICATION_JSON).content("{\"industries\":[\"教育\",\"医疗\"]}")).andExpect(status().isOk());
  mvc.perform(get("/api/assistant/history").header("Authorization",user)).andExpect(status().isOk()).andExpect(jsonPath("$[0].hidden").value(false));
  mvc.perform(delete("/api/opportunities/"+second).header("Authorization",admin).param("version","0")).andExpect(status().isOk());
  mvc.perform(get("/api/assistant/history").header("Authorization",user)).andExpect(status().isOk()).andExpect(jsonPath("$[0].hidden").value(true));
  assertTrue(first>0);
 }
 @Test void revocationDuringModelCallDoesNotReturnOldIndustryAnswer() throws Exception {
  String admin=login("admin");createUser(admin,"scope_race",List.of("教育"));String user=login("scope_race");
  createOpportunity(admin,"DEEP-RACE-01","教育");long id=uid("scope_race");
  when(model.chat(contains("DEEP-RACE-01"),eq(false))).thenAnswer(inv->{db.update("delete from user_industry where user_id=?",id);db.update("insert into user_industry(user_id,industry) values(?,?)",id,"医疗");return "仅应隐藏的教育信息";});
  mvc.perform(post("/api/assistant").header("Authorization",user).contentType(MediaType.APPLICATION_JSON).content("{\"question\":\"DEEP-RACE-01\"}")).andExpect(status().isForbidden());
  mvc.perform(get("/api/assistant/history").header("Authorization",user)).andExpect(status().isOk()).andExpect(jsonPath("$[0].hidden").value(true));
 }
 @Test void partnerTruncationWarningRemainsInSavedHistory() throws Exception {
  String admin=login("admin");StringJoiner terms=new StringJoiner(" ");
  for(int i=0;i<21;i++){String name=String.format("qa-partner-%02d",i);terms.add(name);db.update("insert into ecosystem_partner(partner_name,industry,scene) values(?,?,?)",name,"教育","模拟场景");}
  when(model.chat(anyString(),eq(false))).thenReturn("模拟伙伴摘要");
  String question=json.writeValueAsString(Map.of("question",terms.toString()));
  var response=mvc.perform(post("/api/assistant").header("Authorization",admin).contentType(MediaType.APPLICATION_JSON).content(question)).andExpect(status().isOk()).andExpect(jsonPath("$.truncated").value(true)).andExpect(jsonPath("$.reply").value(org.hamcrest.Matchers.containsString("每类前20条"))).andReturn().getResponse().getContentAsString(java.nio.charset.StandardCharsets.UTF_8);
  long exchange=json.readTree(response).path("id").asLong();
  String stored=db.queryForObject("select answer from assistant_exchange where id=?",String.class,exchange);
  assertNotNull(stored);assertTrue(stored.contains("每类前20条"));
 }
 @Test void multibyteScopeTooLargeFailsBeforeSaving() throws Exception {
  String admin=login("admin");long adminId=uid("admin");
  String industry="测".repeat(40);
  for(int i=0;i<500;i++)db.update("insert into opportunity(code,name,industry,owner) values(?,?,?,?)","QA-BYTES-"+i,"测试商机",industry,"admin");
  long before=Objects.requireNonNull(db.queryForObject("select count(*) from assistant_exchange where user_id=?",Long.class,adminId));
  mvc.perform(post("/api/assistant").header("Authorization",admin).contentType(MediaType.APPLICATION_JSON).content("{\"mode\":\"industry\",\"question\":\"行业分析\"}")).andExpect(status().isBadRequest());
  long after=Objects.requireNonNull(db.queryForObject("select count(*) from assistant_exchange where user_id=?",Long.class,adminId));assertEquals(before,after);
 }
}

