package com.example.opportunity;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
@SpringBootTest(properties={"spring.datasource.url=jdbc:h2:mem:roles_test;MODE=MySQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1","APP_JWT_SECRET=test-secret-for-integration-tests-at-least-32-bytes","APP_BOOTSTRAP_PASSWORD=testpass123"})
@AutoConfigureMockMvc
class RoleRegistrationTest {
 @Autowired MockMvc mvc; @Autowired ObjectMapper json;
 String login(String name) throws Exception {
  String response=mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(Map.of("username",name,"password","testpass123")))).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
  return "Bearer "+json.readTree(response).get("token").asText();
 }
 @Test void registeredRolesCanLogInImmediately() throws Exception {
  String admin=login("admin"); String[] roles={"CLIENT","SUPPORT","SUPERVISOR"};
  for(int i=0;i<roles.length;i++){
   String username="1390000000"+i;
   String input=json.writeValueAsString(Map.of("username",username,"displayName","角色申请","password","testpass123","role",roles[i],"industries",List.of("教育")));
   mvc.perform(post("/api/auth/register").contentType(MediaType.APPLICATION_JSON).content(input)).andExpect(status().isOk());
   String users=mvc.perform(get("/api/users").header("Authorization",admin)).andReturn().getResponse().getContentAsString();
   long id=0;for(var row:json.readTree(users))if(row.get("username").asText().equals(username))id=row.get("id").asLong();
   org.junit.jupiter.api.Assertions.assertTrue(id>0);
   String user=login(username);
   mvc.perform(get("/api/auth/me").header("Authorization",user)).andExpect(status().isOk()).andExpect(jsonPath("$.role").value(roles[i])).andExpect(jsonPath("$.industries[0]").value("教育"));
   mvc.perform(get("/api/users").header("Authorization",user)).andExpect(status().isForbidden());
  }
 }
 @Test void assistantHistoryIsAccountScoped() throws Exception {
  String admin=login("admin");
  mvc.perform(post("/api/users").header("Authorization",admin).contentType(MediaType.APPLICATION_JSON).content("{\"username\":\"history_test\",\"displayName\":\"记录测试\",\"password\":\"testpass123\",\"role\":\"CLIENT\",\"industries\":[\"教育\"]}")).andExpect(status().isOk());
  String user=login("history_test");
  mvc.perform(post("/api/assistant").header("Authorization",user).contentType(MediaType.APPLICATION_JSON).content("{\"question\":\"查找不存在的编号ZXQ-987654321\"}")).andExpect(status().isOk());
  mvc.perform(get("/api/assistant/history").header("Authorization",user)).andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(1)).andExpect(jsonPath("$[0].question").value("查找不存在的编号ZXQ-987654321"));
  mvc.perform(get("/api/assistant/history").header("Authorization",admin)).andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(0));
  mvc.perform(delete("/api/assistant/history").header("Authorization",admin)).andExpect(status().isOk());
  mvc.perform(get("/api/assistant/history").header("Authorization",user)).andExpect(jsonPath("$.length()").value(1));
  mvc.perform(delete("/api/assistant/history").header("Authorization",user)).andExpect(status().isOk());
  mvc.perform(get("/api/assistant/history").header("Authorization",user)).andExpect(jsonPath("$.length()").value(0));
 }
 @Test void sameIndustryCanEditSharedInformation() throws Exception {
  String admin=login("admin");
  for(String[] user:new String[][]{{"editor_test","教育"},{"other_test","医疗"}}){
   mvc.perform(post("/api/users").header("Authorization",admin).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(Map.of("username",user[0],"displayName","测试","password","testpass123","role","CLIENT","industries",List.of(user[1]))))).andExpect(status().isOk());
  }
  String editor=login("editor_test"),other=login("other_test");
  String sol=mvc.perform(multipart("/api/solutions").param("code","EDIT-SHARED").param("name","共享方案").param("category","项目").param("industry","教育").header("Authorization",admin)).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
  long solId=json.readTree(sol).get("id").asLong();
  mvc.perform(multipart("/api/solutions/"+solId).with(req->{req.setMethod("PUT");return req;}).param("code","EDIT-SHARED").param("name","其他行业").param("category","项目").param("industry","教育").param("version","0").header("Authorization",other)).andExpect(status().isForbidden());
  mvc.perform(multipart("/api/solutions/"+solId).with(req->{req.setMethod("PUT");return req;}).param("code","EDIT-SHARED").param("name","行业成员修改").param("category","项目").param("industry","教育").param("version","0").header("Authorization",editor)).andExpect(status().isOk());
  String eco=mvc.perform(post("/api/ecosystem").header("Authorization",admin).contentType(MediaType.APPLICATION_JSON).content("{\"partnerName\":\"行业测试伙伴\",\"industry\":\"教育\"}")).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
  long ecoId=json.readTree(eco).get("id").asLong();
  String body="{\"partnerName\":\"行业更新\",\"industry\":\"教育\",\"version\":0}";
  mvc.perform(put("/api/ecosystem/"+ecoId).header("Authorization",other).contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isForbidden());
  mvc.perform(put("/api/ecosystem/"+ecoId).header("Authorization",editor).contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isOk());
 }
}
