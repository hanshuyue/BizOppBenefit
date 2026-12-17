package com.example.opportunity;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties={"spring.datasource.url=jdbc:h2:mem:testdb;MODE=MySQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1","APP_JWT_SECRET=test-secret-for-integration-tests-at-least-32-bytes","APP_BOOTSTRAP_PASSWORD=testpass123"})
@org.springframework.test.context.TestExecutionListeners({org.springframework.test.context.web.ServletTestExecutionListener.class,org.springframework.test.context.support.DependencyInjectionTestExecutionListener.class})
@AutoConfigureMockMvc
class OpportunityIntegrationTest {
 @Autowired MockMvc mvc; @Autowired ObjectMapper json; @Autowired OpportunityController controller;
 @Test void removedOpportunityImportEndpointsAreUnavailable() throws Exception {
  String admin=login("admin","testpass123");
  for(String path:java.util.List.of("/api/opportunity-imports","/api/opportunity-imports/schema","/api/opportunity-dashboard/sources","/api/opportunity-dashboard/imported"))
   mvc.perform(get(path).header("Authorization",admin)).andExpect(status().isNotFound());
  mvc.perform(post("/api/opportunity-imports").header("Authorization",admin).contentType(MediaType.APPLICATION_JSON).content("{}")).andExpect(status().isNotFound());
 }
 String login(String name,String pass) throws Exception {
  String body=json.writeValueAsString(java.util.Map.of("username",name,"password",pass));
  String response=mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
  return "Bearer "+json.readTree(response).get("token").asText();
 }
 @Test void administratorCanDeleteAnotherAccountAndRevokeItsSessions() throws Exception {
  String admin = login("admin", "testpass123");
  String account = "{\"username\":\"delete_target\",\"displayName\":\"待删除账号\",\"password\":\"testpass123\",\"role\":\"SUPPORT\",\"industries\":[]}";
  mvc.perform(post("/api/users").header("Authorization", admin).contentType(MediaType.APPLICATION_JSON).content(account))
      .andExpect(status().isOk());
  String target = login("delete_target", "testpass123");
  String users = mvc.perform(get("/api/users").header("Authorization", admin))
      .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
  long id = 0, adminId = 0;
  for (var user : json.readTree(users)) {
   if ("delete_target".equals(user.path("username").asText())) id = user.path("id").asLong();
   if ("admin".equals(user.path("username").asText())) adminId = user.path("id").asLong();
  }
  String path = "/api/users/" + id;
  mvc.perform(delete(path).header("Authorization", target)).andExpect(status().isForbidden());
  mvc.perform(delete("/api/users/" + adminId).header("Authorization", admin)).andExpect(status().isBadRequest());
  mvc.perform(delete(path).header("Authorization", admin)).andExpect(status().isNoContent());
  mvc.perform(get("/api/auth/me").header("Authorization", target)).andExpect(status().isUnauthorized());
  mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
      .content("{\"username\":\"delete_target\",\"password\":\"testpass123\"}")).andExpect(status().isUnauthorized());
  mvc.perform(get("/api/users").header("Authorization", admin))
      .andExpect(jsonPath("$[?(@.username == 'delete_target')]").isEmpty());
  mvc.perform(put(path + "/enabled").param("value", "true").header("Authorization", admin))
      .andExpect(status().isNotFound());
  mvc.perform(get(path + "/account-history").header("Authorization", admin))
      .andExpect(jsonPath("$[0].event_type").value("ADMIN_DELETED"));
 }

 @Test void validationAndErrorDispatchDoNotInvalidateSession() throws Exception {
  mvc.perform(get("/internal/health").with(request->{request.setRemoteAddr("127.0.0.1");return request;})).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("UP"));
  mvc.perform(get("/internal/health").with(request->{request.setRemoteAddr("192.0.2.1");return request;})).andExpect(status().isNotFound());
  String admin=login("admin","testpass123");
  mvc.perform(post("/api/opportunities/1/follow-ups").header("Authorization",admin).contentType(MediaType.APPLICATION_JSON).content("{\"content\":\"\"}")).andExpect(status().isBadRequest());
  mvc.perform(get("/api/auth/me").header("Authorization",admin)).andExpect(status().isOk());
  mvc.perform(get("/api/opportunities")).andExpect(status().isUnauthorized());
  mvc.perform(get("/error").with(request -> { request.setDispatcherType(jakarta.servlet.DispatcherType.ERROR); return request; })).andExpect(result -> org.junit.jupiter.api.Assertions.assertNotEquals(401,result.getResponse().getStatus()));
  mvc.perform(post("/api/auth/logout").header("Authorization",admin)).andExpect(status().isOk());
  mvc.perform(get("/api/auth/me").header("Authorization",admin)).andExpect(status().isUnauthorized());
 }
 @Test void roleChangesAndIndustryPermissions() throws Exception {
  String admin=login("admin","testpass123");
  String create="{\"username\":\"role_test\",\"displayName\":\"角色测试\",\"password\":\"testpass123\",\"role\":\"CLIENT\",\"industries\":[\"教育\"]}";
  mvc.perform(post("/api/users").header("Authorization",admin).contentType(MediaType.APPLICATION_JSON).content(create)).andExpect(status().isOk());
  String user=login("role_test","testpass123");
  String rows=mvc.perform(get("/api/users").header("Authorization",admin)).andReturn().getResponse().getContentAsString();
  long id=0; for(var row:json.readTree(rows)) if(row.get("username").asText().equals("role_test")) id=row.get("id").asLong();
  org.junit.jupiter.api.Assertions.assertTrue(id>0);
  var createdHistory=mvc.perform(get("/api/users/"+id+"/account-history").header("Authorization",admin)).andExpect(status().isOk()).andExpect(jsonPath("$[0].event_type").value("ADMIN_CREATED")).andExpect(jsonPath("$[0].actor").value("admin")).andReturn().getResponse().getContentAsString();
  org.junit.jupiter.api.Assertions.assertFalse(createdHistory.contains("testpass123"));
  mvc.perform(get("/api/users/"+id+"/account-history").header("Authorization",user)).andExpect(status().isForbidden());
  mvc.perform(put("/api/users/"+id+"/role").header("Authorization",user).contentType(MediaType.APPLICATION_JSON).content("{\"role\":\"ADMIN\"}")).andExpect(status().isForbidden());
  mvc.perform(put("/api/users/"+id+"/role").header("Authorization",admin).contentType(MediaType.APPLICATION_JSON).content("{\"role\":\"SUPPORT\"}")).andExpect(status().isOk());
  mvc.perform(get("/api/auth/me").header("Authorization",user)).andExpect(status().isUnauthorized());
  mvc.perform(get("/api/users/"+id+"/role-history").header("Authorization",admin)).andExpect(status().isOk()).andExpect(jsonPath("$[0].actor").value("admin")).andExpect(jsonPath("$[0].old_role").value("CLIENT")).andExpect(jsonPath("$[0].new_role").value("SUPPORT"));
  mvc.perform(get("/api/users/"+id+"/role-history").header("Authorization",user)).andExpect(status().isUnauthorized());
  mvc.perform(put("/api/users/"+id+"/role").header("Authorization",admin).contentType(MediaType.APPLICATION_JSON).content("{\"role\":\"SUPPORT\"}")).andExpect(status().isOk());
  mvc.perform(get("/api/users/"+id+"/role-history").header("Authorization",admin)).andExpect(jsonPath("$.length()").value(1));
  String support=login("role_test","testpass123");
  mvc.perform(get("/api/auth/me").header("Authorization",support)).andExpect(jsonPath("$.role").value("SUPPORT"));
  mvc.perform(get("/api/users/"+id+"/role-history").header("Authorization",support)).andExpect(status().isForbidden());
  mvc.perform(put("/api/users/"+id+"/industries").header("Authorization",admin).contentType(MediaType.APPLICATION_JSON).content("{\"industries\":[\"医疗\",\"教育\"]}")).andExpect(status().isOk());
  mvc.perform(get("/api/users/"+id+"/industry-history").header("Authorization",admin)).andExpect(status().isOk()).andExpect(jsonPath("$[0].actor").value("admin")).andExpect(jsonPath("$[0].old_industries").value("[\"教育\"]")).andExpect(jsonPath("$[0].new_industries").value("[\"医疗\",\"教育\"]"));
  mvc.perform(put("/api/users/"+id+"/industries").header("Authorization",admin).contentType(MediaType.APPLICATION_JSON).content("{\"industries\":[\"教育\",\"医疗\"]}")).andExpect(status().isOk());
  mvc.perform(get("/api/users/"+id+"/industry-history").header("Authorization",admin)).andExpect(jsonPath("$.length()").value(1));
  mvc.perform(get("/api/users/"+id+"/industry-history").header("Authorization",support)).andExpect(status().isForbidden());
  var executor=java.util.concurrent.Executors.newFixedThreadPool(2);
  var ready=new java.util.concurrent.CountDownLatch(2); var start=new java.util.concurrent.CountDownLatch(1);
  try {
   final long targetId=id;
   var first=executor.submit(()->{ready.countDown(); start.await(); return mvc.perform(put("/api/users/"+targetId+"/industries").header("Authorization",admin).contentType(MediaType.APPLICATION_JSON).content("{\"industries\":[\"党政\"]}")).andReturn().getResponse().getStatus();});
   var second=executor.submit(()->{ready.countDown(); start.await(); return mvc.perform(put("/api/users/"+targetId+"/industries").header("Authorization",admin).contentType(MediaType.APPLICATION_JSON).content("{\"industries\":[\"交通\"]}")).andReturn().getResponse().getStatus();});
   org.junit.jupiter.api.Assertions.assertTrue(ready.await(5,java.util.concurrent.TimeUnit.SECONDS)); start.countDown();
   org.junit.jupiter.api.Assertions.assertEquals(200,first.get(10,java.util.concurrent.TimeUnit.SECONDS));
   org.junit.jupiter.api.Assertions.assertEquals(200,second.get(10,java.util.concurrent.TimeUnit.SECONDS));
   var history=json.readTree(mvc.perform(get("/api/users/"+id+"/industry-history").header("Authorization",admin)).andReturn().getResponse().getContentAsString());
   org.junit.jupiter.api.Assertions.assertEquals(3,history.size());
   org.junit.jupiter.api.Assertions.assertEquals(history.get(1).get("new_industries").asText(),history.get(0).get("old_industries").asText());
   var current=json.readTree(mvc.perform(get("/api/users/"+id+"/industries").header("Authorization",admin)).andReturn().getResponse().getContentAsString());
   org.junit.jupiter.api.Assertions.assertEquals(current,json.readTree(history.get(0).get("new_industries").asText()));
  } finally { start.countDown(); executor.shutdownNow(); }
  mvc.perform(get("/api/users/"+id+"/enabled-history").header("Authorization",support)).andExpect(status().isForbidden());
  mvc.perform(put("/api/users/"+id+"/enabled").header("Authorization",support).param("value","false")).andExpect(status().isForbidden());
  mvc.perform(put("/api/users/"+id+"/enabled").header("Authorization",admin).param("value","false")).andExpect(status().isOk());
  mvc.perform(get("/api/auth/me").header("Authorization",support)).andExpect(status().isUnauthorized());
  mvc.perform(put("/api/users/"+id+"/enabled").header("Authorization",admin).param("value","false")).andExpect(status().isOk());
  mvc.perform(get("/api/users/"+id+"/enabled-history").header("Authorization",admin)).andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(1)).andExpect(jsonPath("$[0].actor").value("admin")).andExpect(jsonPath("$[0].old_enabled").value(true)).andExpect(jsonPath("$[0].new_enabled").value(false));
  mvc.perform(put("/api/users/"+id+"/enabled").header("Authorization",admin).param("value","true")).andExpect(status().isOk());
  mvc.perform(get("/api/users/"+id+"/enabled-history").header("Authorization",admin)).andExpect(jsonPath("$.length()").value(2)).andExpect(jsonPath("$[0].new_enabled").value(true));
  mvc.perform(put("/api/users/1/enabled").header("Authorization",admin).param("value","false")).andExpect(status().isBadRequest());
  mvc.perform(put("/api/users/"+id+"/password").header("Authorization",admin).contentType(MediaType.APPLICATION_JSON).content("{\"newPassword\":\"new-test-pass\"}")).andExpect(status().isOk());
  var resetHistory=mvc.perform(get("/api/users/"+id+"/account-history").header("Authorization",admin)).andExpect(status().isOk()).andExpect(jsonPath("$[0].event_type").value("PASSWORD_RESET")).andExpect(jsonPath("$[0].actor").value("admin")).andReturn().getResponse().getContentAsString();
  org.junit.jupiter.api.Assertions.assertFalse(resetHistory.contains("new-test-pass"));
  mvc.perform(put("/api/users/1/role").header("Authorization",admin).contentType(MediaType.APPLICATION_JSON).content("{\"role\":\"CLIENT\"}")).andExpect(status().isBadRequest());
 }
 @Test void modelSettingsKeepSecretAndValidate(@org.junit.jupiter.api.io.TempDir java.nio.file.Path dir) throws Exception {
  var service=new ModelService(json,dir.resolve("settings.properties").toString(),"https://api.deepseek.com","deepseek-flash","old-secret");
  service.update("https://api.deepseek.com","deepseek-flash","");
  org.junit.jupiter.api.Assertions.assertEquals("old-secret",service.get().apiKey());
  org.junit.jupiter.api.Assertions.assertThrows(org.springframework.web.server.ResponseStatusException.class,()->service.update("http://localhost:8080","m","test"));
 }
 @Test void catalogScenesRespectIndustry() throws Exception {
  var education=controller.scenesFor("教育");
  org.junit.jupiter.api.Assertions.assertFalse(education.isEmpty());
  org.junit.jupiter.api.Assertions.assertTrue(controller.catalog().stream().anyMatch(p->p.industry().equals("教育") && education.contains(p.scene())));
  org.junit.jupiter.api.Assertions.assertTrue(controller.scenesFor("不存在的行业").isEmpty());
 }
 @Test void accountAndBusinessFlow() throws Exception {
  mvc.perform(get("/api/opportunities")).andExpect(status().isUnauthorized());
  String admin=login("admin","testpass123");
  mvc.perform(post("/api/opportunities").header("Authorization",admin).contentType(MediaType.APPLICATION_JSON).content("{\"code\":\"ADMIN-TEST\",\"name\":\"管理员创建\",\"industry\":\"医疗\"}")).andExpect(status().isOk()).andExpect(jsonPath("$.owner").value("admin"));
  mvc.perform(get("/api/ecosystem").header("Authorization",admin)).andExpect(status().isOk()).andExpect(jsonPath("$.total").value(1523));
  mvc.perform(get("/api/ecosystem/industries").header("Authorization",admin)).andExpect(status().isOk()).andExpect(jsonPath("$",org.hamcrest.Matchers.hasItem("教育")));
  mvc.perform(get("/api/ecosystem").header("Authorization",admin).param("industry","教育")).andExpect(status().isOk()).andExpect(jsonPath("$.items[0].industry").value("教育"));
  mvc.perform(get("/api/ecosystem").header("Authorization",admin).param("industry","")).andExpect(status().isOk()).andExpect(jsonPath("$.total").value(1523));
  String eco="{\"partnerName\":\"隔离测试伙伴\",\"industry\":\"教育\",\"scene\":\"测试场景\",\"contactName\":\"张三\",\"contactPhone\":\"12345678\"}";
  String created=mvc.perform(post("/api/ecosystem").header("Authorization",admin).contentType(MediaType.APPLICATION_JSON).content(eco)).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
  long ecoId=json.readTree(created).get("id").asLong();
  mvc.perform(get("/api/ecosystem").header("Authorization",admin).param("keyword","隔离测试伙伴")).andExpect(status().isOk()).andExpect(jsonPath("$.total").value(1));
  mvc.perform(put("/api/ecosystem/"+ecoId).header("Authorization",admin).contentType(MediaType.APPLICATION_JSON).content(eco.replace("张三","李四").replace("}",",\"version\":0}"))).andExpect(status().isOk()).andExpect(jsonPath("$.contact_name").value("李四"));
  mvc.perform(delete("/api/ecosystem/"+ecoId).header("Authorization",admin).param("version","0")).andExpect(status().isConflict());
  mvc.perform(delete("/api/ecosystem/"+ecoId).header("Authorization",admin).param("version","1")).andExpect(status().isOk());
  var attachment=new org.springframework.mock.web.MockMultipartFile("file","sample.pdf","application/pdf","%PDF-1.4 test".getBytes(java.nio.charset.StandardCharsets.UTF_8));
  mvc.perform(multipart("/api/solutions").file(attachment).param("code","SOL-001").param("name","隔离测试方案").param("category","项目").param("industry","教育").header("Authorization",admin)).andExpect(status().isOk());
  mvc.perform(get("/api/solutions/1").header("Authorization",admin)).andExpect(status().isOk()).andExpect(jsonPath("$.views").value(1));
  mvc.perform(post("/api/solutions/1/reviews").header("Authorization",admin).contentType(MediaType.APPLICATION_JSON).content("{\"score\":4,\"comment\":\"可参考\"}")).andExpect(status().isOk());
  mvc.perform(get("/api/solutions").header("Authorization",admin)).andExpect(status().isOk()).andExpect(jsonPath("$[0].rating").value(4.0));
  mvc.perform(get("/api/solutions/1/file").param("preview","true").header("Authorization",admin)).andExpect(status().isOk()).andExpect(content().contentType(MediaType.APPLICATION_PDF)).andExpect(content().bytes("%PDF-1.4 test".getBytes(java.nio.charset.StandardCharsets.UTF_8)));
  mvc.perform(get("/api/solutions/1/file").header("Authorization",admin)).andExpect(status().isOk());
  mvc.perform(get("/api/solutions").header("Authorization",admin)).andExpect(status().isOk()).andExpect(jsonPath("$[0].downloads").value(1));
  mvc.perform(post("/api/solutions/1/reviews").header("Authorization",admin).contentType(MediaType.APPLICATION_JSON).content("{\"score\":6}")).andExpect(status().isBadRequest());
  mvc.perform(get("/api/model-settings").header("Authorization",admin)).andExpect(status().isOk()).andExpect(jsonPath("$.apiKey").doesNotExist());
  String user="{\"username\":\"client\",\"displayName\":\"客户经理\",\"password\":\"testpass123\",\"role\":\"CLIENT\",\"industries\":[\"教育\"]}";
  mvc.perform(post("/api/users").header("Authorization",admin).contentType(MediaType.APPLICATION_JSON).content(user)).andExpect(status().isOk());
  String client=login("client","testpass123");
  mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON).content("{\"username\":\"client\",\"password\":\"incorrect-password\"}")).andExpect(status().isUnauthorized());
  String loginAudit=mvc.perform(get("/api/operation-logs").header("Authorization",admin).param("actor","client")).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
  org.junit.jupiter.api.Assertions.assertTrue(loginAudit.contains("LOGIN"));
  org.junit.jupiter.api.Assertions.assertTrue(loginAudit.contains("401"));
  org.junit.jupiter.api.Assertions.assertFalse(loginAudit.contains("incorrect-password"));

  mvc.perform(get("/api/operation-logs").header("Authorization",client)).andExpect(status().isForbidden());
  String operationLogs=mvc.perform(get("/api/operation-logs").header("Authorization",admin).param("actor","admin")).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
  org.junit.jupiter.api.Assertions.assertTrue(operationLogs.contains("/api/solutions"));
  org.junit.jupiter.api.Assertions.assertFalse(operationLogs.contains("testpass123"));
  org.junit.jupiter.api.Assertions.assertFalse(operationLogs.contains("%PDF"));
  mvc.perform(get("/api/operation-logs").header("Authorization",admin).param("page","-1")).andExpect(status().isBadRequest());

  mvc.perform(get("/api/model-settings").header("Authorization",client)).andExpect(status().isForbidden());
  mvc.perform(get("/api/users").header("Authorization",client)).andExpect(status().isForbidden());
  String item="{\"code\":\"T001\",\"name\":\"测试商机\",\"industry\":\"教育\",\"amount\":100,\"version\":0,\"category\":\"AICT项目\",\"purchaseMethod\":\"招投标\",\"tenderDate\":\"2026-11-05\",\"fundingSource\":\"专项债\",\"budgetScore\":\"待核实\"}";
  mvc.perform(post("/api/opportunities").header("Authorization",client).contentType(MediaType.APPLICATION_JSON).content(item)).andExpect(status().isOk()).andExpect(jsonPath("$.category").value("AICT项目"));
  mvc.perform(post("/api/opportunities").header("Authorization",client).contentType(MediaType.APPLICATION_JSON).content(item.replace("T001","T002").replace("教育","医疗"))).andExpect(status().isForbidden());
  mvc.perform(put("/api/opportunities/2").header("Authorization",client).contentType(MediaType.APPLICATION_JSON).content(item.replace("测试商机","更新商机"))).andExpect(status().isOk());
  mvc.perform(put("/api/opportunities/2").header("Authorization",client).contentType(MediaType.APPLICATION_JSON).content(item)).andExpect(status().isConflict());
  mvc.perform(post("/api/opportunities/2/follow-ups").header("Authorization",client).contentType(MediaType.APPLICATION_JSON).content("{\"content\":\"已沟通\"}")).andExpect(status().isOk());
  mvc.perform(get("/api/opportunities").header("Authorization",client)).andExpect(status().isOk()).andExpect(jsonPath("$[?(@.id == 2)].latest_follow_up").value(org.hamcrest.Matchers.hasItem("已沟通"))).andExpect(jsonPath("$[?(@.id == 2)].owner_display_name").value(org.hamcrest.Matchers.hasItem("客户经理")));
  mvc.perform(get("/api/opportunities").header("Authorization",admin)).andExpect(status().isOk()).andExpect(jsonPath("$[?(@.id == 2)].latest_follow_up").value(org.hamcrest.Matchers.hasItem("已沟通"))).andExpect(jsonPath("$[?(@.id == 2)].owner_display_name").value(org.hamcrest.Matchers.hasItem("客户经理")));
  mvc.perform(get("/api/opportunities/2/follow-ups").header("Authorization",client))
      .andExpect(status().isOk()).andExpect(jsonPath("$[0].actor_display_name").value("客户经理"));
  mvc.perform(get("/api/solutions/1").header("Authorization",admin))
      .andExpect(status().isOk()).andExpect(jsonPath("$.owner_display_name").value("管理员"))
      .andExpect(jsonPath("$.reviews[0].reviewer_display_name").value("管理员"));
  mvc.perform(get("/api/operation-logs").header("Authorization",admin).param("actor","客户经理"))
      .andExpect(status().isOk()).andExpect(jsonPath("$[0].actor_display_name").value("客户经理"));
  mvc.perform(get("/api/opportunities/2/history").header("Authorization",client)).andExpect(status().isOk()).andExpect(jsonPath("$.length()").isNumber());
  mvc.perform(put("/api/opportunities/2/progress").header("Authorization",client).contentType(MediaType.APPLICATION_JSON).content("{\"partner\":\"合作方\",\"progressStatus\":\"需求沟通\",\"genericProjectCode\":\"P001\",\"version\":1}")).andExpect(status().isOk()).andExpect(jsonPath("$.generic_project_code").value("P001"));
  mvc.perform(put("/api/opportunities/2/closure").header("Authorization",client).contentType(MediaType.APPLICATION_JSON).content("{\"closureStatus\":\"已签约\",\"closureDate\":\"2026-11-05\",\"closureSummary\":\"总结\",\"version\":2}")).andExpect(status().isOk()).andExpect(jsonPath("$.closure_status").value("已签约"));
  mvc.perform(put("/api/opportunities/2/progress").header("Authorization",client).contentType(MediaType.APPLICATION_JSON).content("{\"version\":1}")).andExpect(status().isConflict());
  mvc.perform(get("/api/opportunities").header("Authorization",admin)).andExpect(status().isOk()).andExpect(jsonPath("$[0].name").value("更新商机"));
  byte[] xlsx=mvc.perform(get("/api/opportunities/2/export.xlsx").header("Authorization",client)).andExpect(status().isOk()).andReturn().getResponse().getContentAsByteArray();
  try(var book=new org.apache.poi.xssf.usermodel.XSSFWorkbook(new java.io.ByteArrayInputStream(xlsx))) {
    org.junit.jupiter.api.Assertions.assertEquals(3,book.getNumberOfSheets());
    org.junit.jupiter.api.Assertions.assertEquals("T001",book.getSheet("商机信息").getRow(1).getCell(0).getStringCellValue());
    org.junit.jupiter.api.Assertions.assertEquals("已沟通",book.getSheet("跟进记录").getRow(1).getCell(1).getStringCellValue());
    org.junit.jupiter.api.Assertions.assertTrue(book.getSheet("修改记录").getLastRowNum()>0);
  }
  mvc.perform(get("/api/opportunities/1/export.xlsx").header("Authorization",client)).andExpect(status().isNotFound());
  String educationScene=controller.scenesFor("教育").get(0);
  mvc.perform(get("/api/opportunities/2/scenes").header("Authorization",client)).andExpect(status().isOk()).andExpect(jsonPath("$.industry").value("教育"));
  mvc.perform(post("/api/opportunities/2/partners").header("Authorization",client).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(java.util.Map.of("scene",educationScene)))).andExpect(status().isOk()).andExpect(jsonPath("$.partners[0].industry").value("教育"));
  mvc.perform(post("/api/opportunities/2/partners").header("Authorization",client).contentType(MediaType.APPLICATION_JSON).content("{\"scene\":\"不存在的场景\"}")).andExpect(status().isBadRequest());
  mvc.perform(put("/api/users/2/industries").header("Authorization",client).contentType(MediaType.APPLICATION_JSON).content("{\"industries\":[\"医疗\"]}")).andExpect(status().isForbidden());
  mvc.perform(put("/api/users/2/industries").header("Authorization",admin).contentType(MediaType.APPLICATION_JSON).content("{\"industries\":[\"医疗\"]}")).andExpect(status().isOk());
  mvc.perform(get("/api/opportunities/2").header("Authorization",client)).andExpect(status().isNotFound());
  mvc.perform(post("/api/auth/password").header("Authorization",client).contentType(MediaType.APPLICATION_JSON).content("{\"oldPassword\":\"incorrect\",\"newPassword\":\"newpass123\"}")).andExpect(status().isBadRequest());
  mvc.perform(post("/api/auth/password").header("Authorization",client).contentType(MediaType.APPLICATION_JSON).content("{\"oldPassword\":\"testpass123\",\"newPassword\":\"newpass123\"}")).andExpect(status().isOk());
  mvc.perform(get("/api/opportunities").header("Authorization",client)).andExpect(status().isUnauthorized());
  client=login("client","newpass123");
  mvc.perform(get("/api/opportunities/export.xlsx").header("Authorization",admin)).andExpect(status().isOk()).andExpect(content().contentType("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"));
  mvc.perform(get("/api/opportunities/export.xlsx").header("Authorization",client)).andExpect(status().isForbidden());
  String mobile="{\"name\":\"手机商机\",\"industry\":\"医疗\",\"overview\":\"客户需要建设平台\"}";
  mvc.perform(post("/api/opportunities/mobile").contentType(MediaType.APPLICATION_JSON).content(mobile)).andExpect(status().isUnauthorized());
  mvc.perform(post("/api/opportunities/mobile").header("Authorization",client).contentType(MediaType.APPLICATION_JSON).content(mobile.replace("医疗","教育"))).andExpect(status().isForbidden());
  String mobileResult=mvc.perform(post("/api/opportunities/mobile").header("Authorization",client).contentType(MediaType.APPLICATION_JSON).content(mobile)).andExpect(status().isOk()).andExpect(jsonPath("$.owner").value("client")).andExpect(jsonPath("$.overview").value("客户需要建设平台")).andExpect(jsonPath("$.mobile_initial").value(true)).andReturn().getResponse().getContentAsString();
  long mobileId=json.readTree(mobileResult).get("id").asLong();
  mvc.perform(put("/api/opportunities/"+mobileId+"/progress").header("Authorization",client).contentType(MediaType.APPLICATION_JSON).content("{\"overview\":\"客户需要建设平台\",\"version\":0}")).andExpect(status().isOk()).andExpect(jsonPath("$.mobile_initial").value(false));
  mvc.perform(get("/api/opportunities").header("Authorization",admin)).andExpect(status().isOk()).andExpect(jsonPath("$[0].name").value("手机商机"));
  mvc.perform(post("/api/auth/register").contentType(MediaType.APPLICATION_JSON).content("{\"role\":\"CLIENT\",\"username\":\"invalid\",\"displayName\":\"新用户\",\"password\":\"testpass123\",\"industries\":[\"教育\"]}")).andExpect(status().isBadRequest());
  mvc.perform(post("/api/auth/register").contentType(MediaType.APPLICATION_JSON).content("{\"role\":\"CLIENT\",\"username\":\"13800000001\",\"displayName\":\"新用户\",\"password\":\"testpass123\",\"industries\":[\"教育\"]}")).andExpect(status().isOk());
  mvc.perform(get("/api/users/3/account-history").header("Authorization",admin)).andExpect(status().isOk()).andExpect(jsonPath("$[0].event_type").value("SELF_REGISTERED"));
  var img=new java.awt.image.BufferedImage(4,4,java.awt.image.BufferedImage.TYPE_INT_RGB);
  var bytes=new java.io.ByteArrayOutputStream(); javax.imageio.ImageIO.write(img,"png",bytes);
  var imageFile=new org.springframework.mock.web.MockMultipartFile("file","avatar.png","image/png",bytes.toByteArray());
  mvc.perform(multipart("/api/auth/avatar").file(imageFile).with(request->{request.setMethod("PUT");return request;}).header("Authorization",admin)).andExpect(status().isOk());
  mvc.perform(get("/api/auth/me").header("Authorization",admin)).andExpect(jsonPath("$.avatar").value(org.hamcrest.Matchers.startsWith("data:image/jpeg;base64,")));
  mvc.perform(delete("/api/auth/avatar").header("Authorization",admin)).andExpect(status().isOk());
  mvc.perform(get("/api/auth/me").header("Authorization",admin)).andExpect(jsonPath("$.avatar").value(""));
  String newUser=login("13800000001","testpass123");
  mvc.perform(put("/api/users/3/password").header("Authorization",client).contentType(MediaType.APPLICATION_JSON).content("{\"newPassword\":\"changed123\"}")).andExpect(status().isForbidden());
  mvc.perform(put("/api/users/3/password").header("Authorization",admin).contentType(MediaType.APPLICATION_JSON).content("{\"newPassword\":\"changed123\"}")).andExpect(status().isOk());
  mvc.perform(get("/api/auth/me").header("Authorization",newUser)).andExpect(status().isUnauthorized());
  login("13800000001","changed123");
  mvc.perform(post("/api/users").header("Authorization",admin).contentType(MediaType.APPLICATION_JSON).content("{\"username\":\"13800000002\",\"displayName\":\"支撑\",\"password\":\"testpass123\",\"role\":\"SUPPORT\",\"industries\":[\"教育\"]}")).andExpect(status().isOk());
  String support=login("13800000002","testpass123");
  mvc.perform(get("/api/opportunities/2").header("Authorization",support)).andExpect(status().isOk());
  mvc.perform(put("/api/opportunities/2/progress").header("Authorization",support).contentType(MediaType.APPLICATION_JSON).content("{\"version\":3}")).andExpect(status().isOk());
  mvc.perform(post("/api/auth/register").contentType(MediaType.APPLICATION_JSON).content("{\"username\":\"13800000003\",\"displayName\":\"管理员\",\"password\":\"testpass123\",\"role\":\"ADMIN\",\"industries\":[\"教育\"]}")).andExpect(status().isBadRequest());
  mvc.perform(post("/api/users").header("Authorization",admin).contentType(MediaType.APPLICATION_JSON).content("{\"username\":\"13800000003\",\"displayName\":\"部门经理\",\"password\":\"testpass123\",\"role\":\"SUPERVISOR\",\"industries\":[]}")).andExpect(status().isOk());
  String manager=login("13800000003","testpass123");
  mvc.perform(get("/api/opportunities/1").header("Authorization",manager)).andExpect(status().isOk());
  mvc.perform(put("/api/opportunities/2/progress").header("Authorization",manager).contentType(MediaType.APPLICATION_JSON).content("{\"version\":4,\"partner\":\"更新合作方\"}")).andExpect(status().isForbidden());
  String managerRows=mvc.perform(get("/api/users").header("Authorization",admin)).andReturn().getResponse().getContentAsString();
  long managerId=0; for(var row:json.readTree(managerRows)) if(row.get("username").asText().equals("13800000003")) managerId=row.get("id").asLong();
  mvc.perform(put("/api/users/"+managerId+"/industries").header("Authorization",admin).contentType(MediaType.APPLICATION_JSON).content("{\"industries\":[\"教育\"]}")).andExpect(status().isOk());
  mvc.perform(put("/api/opportunities/2/progress").header("Authorization",manager).contentType(MediaType.APPLICATION_JSON).content("{\"version\":4,\"partner\":\"更新合作方\"}")).andExpect(status().isOk());
  mvc.perform(post("/api/opportunities").header("Authorization",manager).contentType(MediaType.APPLICATION_JSON).content("{\"code\":\"DENIED\",\"name\":\"跨行业\",\"industry\":\"医疗\"}")).andExpect(status().isForbidden());
  String cross=mvc.perform(post("/api/opportunities").header("Authorization",admin).contentType(MediaType.APPLICATION_JSON).content("{\"code\":\"CROSS-OWNER\",\"name\":\"跨负责人\",\"industry\":\"教育\"}")).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
  long crossId=json.readTree(cross).get("id").asLong();
  String educationUser=login("13800000001","changed123");
  mvc.perform(get("/api/opportunities/"+crossId).header("Authorization",educationUser)).andExpect(status().isOk());
  mvc.perform(put("/api/opportunities/"+crossId+"/progress").header("Authorization",educationUser).contentType(MediaType.APPLICATION_JSON).content("{\"version\":0,\"overview\":\"同一行业编辑\"}")).andExpect(status().isOk());
  mvc.perform(put("/api/opportunities/"+crossId).header("Authorization",support).contentType(MediaType.APPLICATION_JSON).content("{\"code\":\"CROSS-OWNER\",\"name\":\"支撑经理编辑\",\"industry\":\"教育\",\"amount\":12345.67,\"version\":1}")).andExpect(status().isOk()).andExpect(jsonPath("$.amount").value(12345.67));
  mvc.perform(put("/api/opportunities/"+crossId).header("Authorization",support).contentType(MediaType.APPLICATION_JSON).content("{\"code\":\"CROSS-OWNER\",\"name\":\"跨行业\",\"industry\":\"医疗\",\"version\":2}")).andExpect(status().isForbidden());
  mvc.perform(get("/api/opportunities/"+crossId).header("Authorization",client)).andExpect(status().isNotFound());
  // New status, scoped special-bond export and reversible deletion use isolated records.
  String bond=mvc.perform(post("/api/opportunities").header("Authorization",admin).contentType(MediaType.APPLICATION_JSON).content("{\"code\":\"BOND-TEST\",\"name\":\"债券测试\",\"industry\":\"教育\",\"amount\":12345.67,\"fundingSource\":\"专项债\"}")).andExpect(status().isOk()).andExpect(jsonPath("$.business_status").value("跟进")).andReturn().getResponse().getContentAsString();
  long bondId=json.readTree(bond).get("id").asLong();
  mvc.perform(put("/api/opportunities/"+bondId+"/status").header("Authorization",educationUser).contentType(MediaType.APPLICATION_JSON).content("{\"status\":\"暂停\",\"version\":0}")).andExpect(status().isOk()).andExpect(jsonPath("$.business_status").value("暂停"));
  mvc.perform(put("/api/opportunities/"+bondId+"/status").header("Authorization",educationUser).contentType(MediaType.APPLICATION_JSON).content("{\"status\":\"跟进\",\"version\":0}")).andExpect(status().isConflict());
  mvc.perform(put("/api/opportunities/"+bondId+"/status").header("Authorization",educationUser).contentType(MediaType.APPLICATION_JSON).content("{\"status\":\"无效\",\"version\":1}")).andExpect(status().isBadRequest());
  mvc.perform(put("/api/opportunities/"+bondId+"/status").header("Authorization",educationUser).contentType(MediaType.APPLICATION_JSON).content("{\"status\":\"签约\",\"progressStatus\":\"需求沟通\",\"version\":1}")).andExpect(status().isBadRequest());
  mvc.perform(put("/api/opportunities/"+bondId+"/status").header("Authorization",educationUser).contentType(MediaType.APPLICATION_JSON).content("{\"status\":\"跟进\",\"progressStatus\":\"方案递送\",\"version\":1}")).andExpect(status().isOk()).andExpect(jsonPath("$.progress_status").value("方案递送"));
  mvc.perform(put("/api/opportunities/"+bondId+"/status").header("Authorization",educationUser).contentType(MediaType.APPLICATION_JSON).content("{\"status\":\"签约\",\"version\":2}")).andExpect(status().isOk()).andExpect(jsonPath("$.business_status").value("签约")).andExpect(jsonPath("$.progress_status").value("方案递送"));
  mvc.perform(put("/api/opportunities/"+bondId+"/status").header("Authorization",educationUser).contentType(MediaType.APPLICATION_JSON).content("{\"status\":\"终止\",\"version\":3}")).andExpect(status().isOk()).andExpect(jsonPath("$.business_status").value("终止"));
  mvc.perform(put("/api/opportunities/"+bondId+"/progress").header("Authorization",educationUser).contentType(MediaType.APPLICATION_JSON).content("{\"progressStatus\":\"需求沟通\",\"version\":4}")).andExpect(status().isOk()).andExpect(jsonPath("$.business_status").value("终止"));
  mvc.perform(get("/api/opportunities/"+bondId).header("Authorization",client)).andExpect(status().isNotFound());
  byte[] bondExport=mvc.perform(get("/api/opportunities/special-bonds/export.xlsx").header("Authorization",educationUser)).andExpect(status().isOk()).andReturn().getResponse().getContentAsByteArray();
  try(var book=new org.apache.poi.xssf.usermodel.XSSFWorkbook(new java.io.ByteArrayInputStream(bondExport))) {
   var sheet=book.getSheet("商机信息");
   var row=java.util.stream.IntStream.rangeClosed(1,sheet.getLastRowNum()).mapToObj(sheet::getRow).filter(r->"BOND-TEST".equals(r.getCell(0).getStringCellValue())).findFirst().orElseThrow();
   org.junit.jupiter.api.Assertions.assertEquals("1.234567",row.getCell(5).getStringCellValue());
  }
  mvc.perform(delete("/api/opportunities/"+bondId).header("Authorization",client).param("version","5")).andExpect(status().isNotFound());
  mvc.perform(delete("/api/opportunities/"+bondId).header("Authorization",educationUser).param("version","0")).andExpect(status().isConflict());
  mvc.perform(delete("/api/opportunities/"+bondId).header("Authorization",educationUser).param("version","5")).andExpect(status().isOk());
  mvc.perform(get("/api/opportunities/"+bondId).header("Authorization",admin)).andExpect(status().isNotFound());
  byte[] emptyExport=mvc.perform(get("/api/opportunities/special-bonds/export.xlsx").header("Authorization",educationUser)).andExpect(status().isOk()).andReturn().getResponse().getContentAsByteArray();
  try(var book=new org.apache.poi.xssf.usermodel.XSSFWorkbook(new java.io.ByteArrayInputStream(emptyExport))) {var sheet=book.getSheet("商机信息");org.junit.jupiter.api.Assertions.assertTrue(java.util.stream.IntStream.rangeClosed(1,sheet.getLastRowNum()).mapToObj(sheet::getRow).noneMatch(r->"BOND-TEST".equals(r.getCell(0).getStringCellValue())));}
  // A solution can be maintained by its owner or an administrator, with stale versions rejected.
  mvc.perform(multipart("/api/solutions/1").with(request->{request.setMethod("PUT");return request;}).param("code","SOL-001").param("name","越权修改").param("category","项目").param("industry","教育").param("version","0").header("Authorization",client)).andExpect(status().isForbidden());
  mvc.perform(multipart("/api/solutions/1").with(request->{request.setMethod("PUT");return request;}).param("code","SOL-001").param("name","更新方案").param("category","项目").param("industry","教育").param("version","0").header("Authorization",admin)).andExpect(status().isOk());
  mvc.perform(get("/api/solutions/1/file").param("preview","true").header("Authorization",admin)).andExpect(status().isOk()).andExpect(content().contentType(MediaType.APPLICATION_PDF));
  byte[] replacement="%PDF-1.4 replacement".getBytes(java.nio.charset.StandardCharsets.UTF_8);
  var replacementFile=new org.springframework.mock.web.MockMultipartFile("file","replacement.pdf","application/pdf",replacement);
  mvc.perform(multipart("/api/solutions/1").file(replacementFile).with(request->{request.setMethod("PUT");return request;}).param("code","SOL-001").param("name","更新附件").param("category","项目").param("industry","教育").param("version","1").header("Authorization",admin)).andExpect(status().isOk());
  mvc.perform(get("/api/solutions/1/file").header("Authorization",admin)).andExpect(status().isOk()).andExpect(content().bytes(replacement));
  byte[] mobilePng=new byte[]{(byte)0x89,0x50,0x4e,0x47,0x0d,0x0a,0x1a,0x0a,1,2,3};
  var mobileImage=new org.springframework.mock.web.MockMultipartFile("file","tempfile","application/octet-stream",mobilePng);
  mvc.perform(multipart("/api/solutions/1/mobile-update").file(mobileImage).param("code","SOL-001").param("name","手机更新").param("category","项目").param("industry","教育").param("version","2").header("Authorization",client)).andExpect(status().isForbidden());
  mvc.perform(multipart("/api/solutions/1/mobile-update").file(mobileImage).param("code","SOL-001").param("name","手机更新").param("category","项目").param("industry","教育").param("version","1").header("Authorization",admin)).andExpect(status().isConflict());
  mvc.perform(multipart("/api/solutions/1/mobile-update").file(mobileImage).param("code","SOL-001").param("name","手机更新").param("category","项目").param("industry","教育").param("version","2").header("Authorization",admin)).andExpect(status().isOk());
  mvc.perform(get("/api/solutions/1/file").param("preview","true").header("Authorization",admin)).andExpect(status().isOk()).andExpect(content().contentType(MediaType.IMAGE_PNG)).andExpect(content().bytes(mobilePng));
  mvc.perform(delete("/api/solutions/1").param("version","0").header("Authorization",admin)).andExpect(status().isConflict());
  mvc.perform(delete("/api/solutions/1").param("version","3").header("Authorization",admin)).andExpect(status().isOk());
  mvc.perform(get("/api/solutions/1").header("Authorization",admin)).andExpect(status().isNotFound());
  mvc.perform(get("/api/solutions/1/file").header("Authorization",admin)).andExpect(status().isNotFound());
  var invalidImage=new org.springframework.mock.web.MockMultipartFile("file","","application/octet-stream","invalid".getBytes(java.nio.charset.StandardCharsets.UTF_8));
  mvc.perform(multipart("/api/solutions").file(invalidImage).param("mobileImage","true").param("code","SOL-MOBILE").param("name","手机图片").param("category","项目").param("industry","教育").header("Authorization",admin)).andExpect(status().isBadRequest());
  var noNameImage=new org.springframework.mock.web.MockMultipartFile("file","","application/octet-stream",mobilePng);
  String mobileCreated=mvc.perform(multipart("/api/solutions").file(noNameImage).param("mobileImage","true").param("code","SOL-MOBILE").param("name","手机图片").param("category","项目").param("industry","教育").header("Authorization",admin)).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
  long mobileSolutionId=json.readTree(mobileCreated).get("id").asLong();
  mvc.perform(get("/api/solutions/"+mobileSolutionId+"/file").param("preview","true").header("Authorization",admin)).andExpect(status().isOk()).andExpect(content().contentType(MediaType.IMAGE_PNG)).andExpect(content().bytes(mobilePng));
  mvc.perform(delete("/api/solutions/"+mobileSolutionId).param("version","0").header("Authorization",admin)).andExpect(status().isOk());
  mvc.perform(post("/api/auth/logout").header("Authorization",client)).andExpect(status().isOk());
  mvc.perform(get("/api/opportunities").header("Authorization",client)).andExpect(status().isUnauthorized());
  var users = json.readTree(mvc.perform(get("/api/users").header("Authorization",admin))
      .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
  long sourceId = 0;
  long targetId = 0;
  for (var account : users) {
   if ("client".equals(account.path("username").asText())) sourceId = account.path("id").asLong();
   if ("admin".equals(account.path("username").asText())) targetId = account.path("id").asLong();
  }
  String accountPath = "/api/users/" + sourceId;
  String transfer = "{\"targetUserId\":" + targetId + "}";
  mvc.perform(post(accountPath + "/transfer-ownership").header("Authorization",admin)
      .contentType(MediaType.APPLICATION_JSON).content(transfer)).andExpect(status().isConflict());
  mvc.perform(delete(accountPath).header("Authorization",admin)).andExpect(status().isNoContent());
  mvc.perform(get("/api/users/deleted").header("Authorization",admin))
      .andExpect(jsonPath("$[?(@.username == 'client')].username").value(org.hamcrest.Matchers.hasItem("client")));
  mvc.perform(post(accountPath + "/transfer-ownership").header("Authorization",admin)
      .contentType(MediaType.APPLICATION_JSON).content(transfer)).andExpect(status().isOk())
      .andExpect(jsonPath("$.opportunities").isNumber()).andExpect(jsonPath("$.solutions").value(0));
  mvc.perform(get("/api/opportunities/2").header("Authorization",admin))
      .andExpect(jsonPath("$.owner").value("admin"));
 }

}

