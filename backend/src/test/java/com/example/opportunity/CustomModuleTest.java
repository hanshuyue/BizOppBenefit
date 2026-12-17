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

@SpringBootTest(properties={"spring.datasource.url=jdbc:h2:mem:modules;MODE=MySQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1","APP_JWT_SECRET=test-secret-for-integration-tests-at-least-32-bytes","APP_BOOTSTRAP_PASSWORD=testpass123"})
@org.springframework.test.context.TestExecutionListeners({org.springframework.test.context.web.ServletTestExecutionListener.class,org.springframework.test.context.support.DependencyInjectionTestExecutionListener.class})
@AutoConfigureMockMvc
class CustomModuleTest {
 @Autowired MockMvc mvc;
 @Autowired ObjectMapper json;
 String login(String name) throws Exception {
  String response=mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
   .content(json.writeValueAsString(java.util.Map.of("username",name,"password","testpass123"))))
   .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
  return "Bearer "+json.readTree(response).get("token").asText();
 }
 @Test void publishAndSubmit() throws Exception {
  String admin=login("admin");
  mvc.perform(post("/api/users").header("Authorization",admin).contentType(MediaType.APPLICATION_JSON).content("""
   {"username":"moduser","displayName":"Tester","password":"testpass123","role":"SUPPORT","industries":[]}
   """)).andExpect(status().isOk());
  String user=login("moduser");
  String body="""
   {"name":"Visits","menuGroup":"Customers","menuLabel":"Register","fields":[{"label":"Client","type":"text","required":true},{"label":"Visit","type":"date"},{"label":"Owner","type":"person"}]}
   """;
  mvc.perform(post("/api/modules").header("Authorization",user).contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isForbidden());
  var result=mvc.perform(post("/api/modules").header("Authorization",admin).contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isOk()).andReturn();
  mvc.perform(post("/api/modules").header("Authorization",admin).contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isConflict());
  mvc.perform(get("/api/modules").header("Authorization",user)).andExpect(jsonPath("$[0].name").value("Visits"));
  String path="/api/modules/"+json.readTree(result.getResponse().getContentAsString()).get("id").asText()+"/records";
  for(var bad: java.util.List.of(java.util.List.of("","",""),java.util.List.of("x","2026-02-30",""),java.util.List.of("x","","999999")))
   mvc.perform(post(path).header("Authorization",user).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(bad))).andExpect(status().isBadRequest());
  var people=mvc.perform(get(path.replace("/records","/people")).header("Authorization",user)).andExpect(status().isOk()).andReturn();
  String person=json.readTree(people.getResponse().getContentAsString()).get(0).get("id").asText();
  for(String token:java.util.List.of(admin,user))
   mvc.perform(post(path).header("Authorization",token).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(java.util.List.of("x","2024-12-31",person)))).andExpect(status().isOk());
  mvc.perform(get(path).header("Authorization",user)).andExpect(jsonPath("$.total").value(1)).andExpect(jsonPath("$.rows[0].owner").value("Tester"));
  mvc.perform(get(path).header("Authorization",admin)).andExpect(jsonPath("$.total").value(2));
 
  String url=path.replace("/records","");
  mvc.perform(get("/api/modules").header("Authorization",user)).andExpect(jsonPath("$[0].menuGroup").value("Customers")).andExpect(jsonPath("$[0].menuLabel").value("Register"));
  var own=mvc.perform(get(path).header("Authorization",user)).andExpect(jsonPath("$.rows[0].editable").value(true)).andReturn();
  String editPath=path+"/"+json.readTree(own.getResponse().getContentAsByteArray()).at("/rows/0/id").asText()+"?revision=1&version=1";
  String changed=json.writeValueAsString(java.util.List.of("updated","2024-12-31",person));

  mvc.perform(put(editPath).header("Authorization",user).contentType(MediaType.APPLICATION_JSON).content(changed)).andExpect(status().isOk());
  mvc.perform(put(editPath).header("Authorization",user).contentType(MediaType.APPLICATION_JSON).content(changed)).andExpect(status().isConflict());
  mvc.perform(get(path).header("Authorization",user)).andExpect(jsonPath("$.rows[0].answers[0].value").value("updated")).andExpect(jsonPath("$.rows[0].version").value(2));
  mvc.perform(put(editPath.replace("version=1","version=2")).header("Authorization",admin).contentType(MediaType.APPLICATION_JSON).content(changed)).andExpect(status().isOk());
  mvc.perform(get(path).header("Authorization",user)).andExpect(jsonPath("$.rows[0].owner").value("Tester")).andExpect(jsonPath("$.rows[0].version").value(3));
  String export=url+"/export.xlsx";
  String single=json.writeValueAsString(java.util.Map.of("recordId",json.readTree(own.getResponse().getContentAsByteArray()).at("/rows/0/id").asText()));
  String quarter="""
    {"period":{"index":1,"unit":"quarter","year":2024,"part":4}}
    """;
  for (String request:java.util.List.of(single,quarter,quarter.replace("quarter","month").replace(":4",":12"),quarter.replace("quarter","year").replace(":4",":1"))) {
   var bytes=mvc.perform(post(export).header("Authorization",admin).contentType(MediaType.APPLICATION_JSON).content(request))
    .andExpect(status().isOk()).andReturn().getResponse().getContentAsByteArray();
   try(var book=new org.apache.poi.xssf.usermodel.XSSFWorkbook(new java.io.ByteArrayInputStream(bytes))){
    org.junit.jupiter.api.Assertions.assertEquals(request.equals(single)?1:2,book.getSheetAt(0).getLastRowNum());
   }
  }
  mvc.perform(post(path+"/search").header("Authorization",admin).contentType(MediaType.APPLICATION_JSON).content(quarter.replace(":4",":3")))
   .andExpect(status().isOk()).andExpect(jsonPath("$.total").value(0));
  mvc.perform(post(path+"/search").header("Authorization",admin).contentType(MediaType.APPLICATION_JSON).content(quarter.replace(":1,",":0,")))
   .andExpect(status().isBadRequest());
  checkExport(export,user,1);
  checkExport(export,admin,2);
  String filters="""
   {"keyword":"UPD","filters":[{"index":0,"text":"date"},{"index":1,"lower":"2024-12-31","upper":"2024-12-31"}]}
   """;
  mvc.perform(post(path+"/search").header("Authorization",admin).contentType(MediaType.APPLICATION_JSON).content(filters))
   .andExpect(status().isOk()).andExpect(jsonPath("$.total").value(1)).andExpect(jsonPath("$.rows[0].owner").value("Tester"));
  mvc.perform(post(path+"/search").header("Authorization",user).contentType(MediaType.APPLICATION_JSON).content("{}"))
   .andExpect(status().isOk()).andExpect(jsonPath("$.total").value(1));
  mvc.perform(post(path+"/search").header("Authorization",user).contentType(MediaType.APPLICATION_JSON).content(filters.replace("2024-12-31","2024-11-31")))
   .andExpect(status().isBadRequest());
  var filteredBytes=mvc.perform(post(export).header("Authorization",admin).contentType(MediaType.APPLICATION_JSON).content(filters))
   .andExpect(status().isOk()).andReturn().getResponse().getContentAsByteArray();
  try(var filteredBook=new org.apache.poi.xssf.usermodel.XSSFWorkbook(new java.io.ByteArrayInputStream(filteredBytes))){
   org.junit.jupiter.api.Assertions.assertEquals(1,filteredBook.getSheetAt(0).getLastRowNum());
  }
  mvc.perform(get(export+"?fieldsOnly=true").header("Authorization",user)).andExpect(status().isForbidden());
  String disabled=body.replace("Visits","Followups").replace("Register","Followups").replaceFirst("[{]","{\"enabled\":false,\"revision\":1,");
  mvc.perform(put(url).header("Authorization",user).contentType(MediaType.APPLICATION_JSON).content(disabled)).andExpect(status().isForbidden());
  mvc.perform(put(url).header("Authorization",admin).contentType(MediaType.APPLICATION_JSON).content(disabled.replace("Client","Other"))).andExpect(status().isBadRequest());
  mvc.perform(put(url).header("Authorization",admin).contentType(MediaType.APPLICATION_JSON).content(disabled)).andExpect(status().isOk());
  mvc.perform(get("/api/modules").header("Authorization",user)).andExpect(jsonPath("$.length()").value(0));
  mvc.perform(get(path).header("Authorization",user)).andExpect(status().isNotFound());
  mvc.perform(get(export).header("Authorization",user)).andExpect(status().isNotFound());
  try(var book=download(export+"?fieldsOnly=true",admin)){
   org.junit.jupiter.api.Assertions.assertEquals(1,book.getNumberOfSheets());
   org.junit.jupiter.api.Assertions.assertEquals("Client",book.getSheetAt(0).getRow(1).getCell(1).getStringCellValue());
  }
  mvc.perform(delete(url+"?revision=2").header("Authorization",user)).andExpect(status().isForbidden());
  mvc.perform(delete(url+"?revision=2").header("Authorization",admin)).andExpect(status().isOk());
  mvc.perform(get("/api/modules").header("Authorization",admin)).andExpect(jsonPath("$[0].archived").value(true)).andExpect(jsonPath("$[0].name").value("Followups"));
  mvc.perform(get("/api/modules").header("Authorization",user)).andExpect(jsonPath("$.length()").value(0));
  mvc.perform(get(export+"?fieldsOnly=true").header("Authorization",admin)).andExpect(status().isNotFound());
  mvc.perform(post(url+"/restore?revision=3").header("Authorization",user)).andExpect(status().isForbidden());
  mvc.perform(post(url+"/restore?revision=3").header("Authorization",admin)).andExpect(status().isOk());
  mvc.perform(get(path).header("Authorization",admin)).andExpect(status().isNotFound());
  mvc.perform(put(url).header("Authorization",admin).contentType(MediaType.APPLICATION_JSON).content(disabled)).andExpect(status().isConflict());
  mvc.perform(put(url).header("Authorization",admin).contentType(MediaType.APPLICATION_JSON).content(disabled.replace("false","true").replace(":1,",":4,"))).andExpect(status().isOk());
  mvc.perform(get(path).header("Authorization",admin)).andExpect(jsonPath("$.total").value(2));
  mvc.perform(post(path).header("Authorization",user).contentType(MediaType.APPLICATION_JSON).content("[\"x\",\"\",\"\"]")).andExpect(status().isConflict());
  var empty=mvc.perform(post("/api/modules").header("Authorization",admin).contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isOk()).andReturn();
  String newId=json.readTree(empty.getResponse().getContentAsString()).get("id").asText();
  checkExport("/api/modules/"+newId+"/export.xlsx",admin,0);
  mvc.perform(delete("/api/modules/"+newId+"?revision=1").header("Authorization",admin)).andExpect(status().isOk());
  mvc.perform(post("/api/modules").header("Authorization",admin).contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isOk());
  mvc.perform(post("/api/modules/"+newId+"/restore?revision=2").header("Authorization",admin)).andExpect(status().isConflict());
  String rename=json.writeValueAsString(java.util.Map.of("current","Customers","replacement","Partners"));
  mvc.perform(put("/api/modules/groups/rename").header("Authorization",user).contentType(MediaType.APPLICATION_JSON).content(rename)).andExpect(status().isForbidden());
  mvc.perform(put("/api/modules/groups/rename").header("Authorization",admin).contentType(MediaType.APPLICATION_JSON).content(rename)).andExpect(status().isOk());
  mvc.perform(get("/api/modules").header("Authorization",user)).andExpect(jsonPath("$[0].menuGroup").value("Partners"));
  String groups="/api/modules/groups";
  var type=MediaType.APPLICATION_JSON;
  String title=json.writeValueAsString(java.util.Map.of("title","Tasks"));
  mvc.perform(post(groups).header("Authorization",user).contentType(type).content(title)).andExpect(status().isForbidden());
  mvc.perform(post(groups).header("Authorization",admin).contentType(type).content(title)).andExpect(status().isOk());
  mvc.perform(get(groups).header("Authorization",admin)).andExpect(jsonPath("$[1]").value("Tasks"));
  mvc.perform(delete(groups+"?title=Partners").header("Authorization",admin)).andExpect(status().isConflict());
  mvc.perform(delete(groups+"?title=Tasks").header("Authorization",admin)).andExpect(status().isOk());
  String choice="""
   {"name":"Survey","menuGroup":"Partners","menuLabel":"Questionnaire","fields":[
    {"label":"Status","type":"select","options":["A","AA"]},
    {"label":"Result","type":"radio","options":["Yes","No"]},
    {"label":"Channels","type":"multi","options":["Web","App"]},
    {"label":"Stars","type":"rating"},{"label":"Phone","type":"phone"},{"label":"Contact","type":"email"}]}
   """;
  var survey=mvc.perform(post("/api/modules").header("Authorization",admin).contentType(type).content(choice)).andExpect(status().isOk()).andReturn();
  String base="/api/modules/"+json.readTree(survey.getResponse().getContentAsByteArray()).get("id").asText();
  String answers=json.writeValueAsString(java.util.List.of("AA","Yes","Web、App","5","13800000000","a@example.com"));
  for(String invalid:java.util.List.of(answers.replace("Web","Bad"),answers.replace("138","123"),answers.replace("@",""),answers.replace("AA","B")))
   mvc.perform(post(base+"/records").header("Authorization",user).contentType(type).content(invalid)).andExpect(status().isBadRequest());
  mvc.perform(post(base+"/records").header("Authorization",user).contentType(type).content(answers)).andExpect(status().isOk());
  String search="""
   {"filters":[{"index":0,"text":"AA"},{"index":2,"text":"App"}]}
   """;
  mvc.perform(post(base+"/records/search").header("Authorization",user).contentType(type).content(search)).andExpect(jsonPath("$.total").value(1));
  mvc.perform(post(base+"/records/search").header("Authorization",user).contentType(type).content(search.replace("AA","A"))).andExpect(jsonPath("$.total").value(0));
  try(var book=download(base+"/export.xlsx",user)){
    org.junit.jupiter.api.Assertions.assertEquals("Web、App",book.getSheetAt(1).getRow(3).getCell(4).getStringCellValue());
  }
  var draft=mvc.perform(post("/api/modules").header("Authorization",admin).contentType(type)
    .content(choice.replace("Partners","Tasks").replace("Survey","Temporary"))).andExpect(status().isOk()).andReturn();
  String draftPath="/api/modules/"+json.readTree(draft.getResponse().getContentAsByteArray()).get("id").asText();
  mvc.perform(delete(draftPath+"?revision=1").header("Authorization",admin)).andExpect(status().isOk());
  mvc.perform(delete(groups+"?title=Tasks").header("Authorization",admin)).andExpect(status().isOk());
  mvc.perform(get(groups).header("Authorization",admin)).andExpect(jsonPath("$.length()").value(1));
  mvc.perform(post(draftPath+"/restore?revision=2").header("Authorization",admin)).andExpect(status().isOk());
  mvc.perform(get(groups).header("Authorization",admin)).andExpect(jsonPath("$[1]").value("Tasks"));
  verifyModulePermissions(admin,user,base,choice,answers);
 }

 private void verifyModulePermissions(String admin,String user,String base,String choice,String answers) throws Exception {
  var type=MediaType.APPLICATION_JSON;
  var definition=(com.fasterxml.jackson.databind.node.ObjectNode)json.readTree(choice);
  definition.put("revision",1);
  var policy=definition.putObject("permissions");
  policy.putObject("client").put("scope","none");
  var support=policy.putObject("support").put("scope","all");
  policy.putObject("supervisor").put("scope","none").put("submit",true);
  String path=base+"/records", export=base+"/export.xlsx";
  mvc.perform(post(path).header("Authorization",admin).contentType(type).content(answers)).andExpect(status().isOk());
  mvc.perform(put(base).header("Authorization",user).contentType(type).content(definition.toString())).andExpect(status().isForbidden());
  mvc.perform(put(base).header("Authorization",admin).contentType(type).content(definition.toString())).andExpect(status().isOk());
  var result=mvc.perform(get(path).header("Authorization",user)).andExpect(jsonPath("$.total").value(2))
    .andExpect(jsonPath("$.rows[0].editable").value(false)).andExpect(jsonPath("$.rows[1].editable").value(false)).andReturn();
  var rows=json.readTree(result.getResponse().getContentAsByteArray()).get("rows");
  String record=rows.get(0).get("owner").asText().equals("Tester")?rows.get(0).get("id").asText():rows.get(1).get("id").asText();
  mvc.perform(put(path+"/"+record+"?revision=2&version=1").header("Authorization",user).contentType(type).content(answers)).andExpect(status().isForbidden());
  mvc.perform(post(path+"?revision=2").header("Authorization",user).contentType(type).content(answers)).andExpect(status().isForbidden());
  mvc.perform(get(export).header("Authorization",user)).andExpect(status().isForbidden());
  mvc.perform(post(export).header("Authorization",user).contentType(type).content(json.writeValueAsString(java.util.Map.of("recordId",record)))).andExpect(status().isForbidden());
  mvc.perform(post("/api/auth/register").contentType(type).content("""
   {"role":"SUPPORT","username":"13800003333","displayName":"Applicant","password":"testpass123","industries":["教育"]}
   """)).andExpect(status().isOk());
  String applicant=login("13800003333");
  mvc.perform(get(path).header("Authorization",applicant)).andExpect(status().isForbidden());
  var me=mvc.perform(get("/api/users").header("Authorization",admin)).andExpect(status().isOk()).andReturn();
  String uid=null;
  for(var account:json.readTree(me.getResponse().getContentAsByteArray()))
   if("13800003333".equals(account.path("username").asText())) uid=account.get("id").asText();
  org.junit.jupiter.api.Assertions.assertNotNull(uid);
  String confirm="/api/users/"+uid+"/confirm-module-role";
  String role=json.writeValueAsString(java.util.Map.of("role","SUPPORT"));
  mvc.perform(put(confirm).header("Authorization",applicant).contentType(type).content(role)).andExpect(status().isForbidden());
  mvc.perform(put(confirm).header("Authorization",admin).contentType(type).content(role)).andExpect(status().isOk());
  mvc.perform(get(path).header("Authorization",applicant)).andExpect(jsonPath("$.total").value(2));
  support.put("scope","none").put("submit",true);
  definition.put("revision",2);
  mvc.perform(put(base).header("Authorization",admin).contentType(type).content(definition.toString())).andExpect(status().isOk());
  mvc.perform(post(path+"?revision=3").header("Authorization",user).contentType(type).content(answers)).andExpect(status().isOk());
  mvc.perform(get(path).header("Authorization",user)).andExpect(status().isForbidden());
  mvc.perform(post(path+"/search").header("Authorization",user).contentType(type).content("{}")).andExpect(status().isForbidden());
  support.put("submit",false);
  definition.put("revision",3);
  mvc.perform(put(base).header("Authorization",admin).contentType(type).content(definition.toString())).andExpect(status().isOk());
  mvc.perform(get("/api/modules").header("Authorization",user)).andExpect(jsonPath("$[?(@.name == 'Survey')]").isEmpty());
  mvc.perform(post(path+"?revision=4").header("Authorization",user).contentType(type).content(answers)).andExpect(status().isForbidden());
  mvc.perform(get(path).header("Authorization",admin)).andExpect(jsonPath("$.total").value(3));
  for(String name:java.util.List.of("manager01","admin02")){
   mvc.perform(post("/api/users").header("Authorization",admin).contentType(type).content(json.writeValueAsString(java.util.Map.of(
    "username",name,"password","testpass123","role",name.equals("admin02")?"ADMIN":"SUPERVISOR","displayName",name,"industries",java.util.List.of()))))
    .andExpect(status().isOk());
  }
  String manager=login("manager01"),other=login("admin02");
  mvc.perform(get(path).header("Authorization",manager)).andExpect(jsonPath("$.total").value(3))
    .andExpect(jsonPath("$.rows[0].editable").value(true)).andExpect(jsonPath("$.rows[1].editable").value(true));
  mvc.perform(post(path+"/search").header("Authorization",manager).contentType(type).content("{}"))
    .andExpect(jsonPath("$.total").value(3)).andExpect(jsonPath("$.rows[2].editable").value(true));
  String modify=path+"/"+record+"?revision=4&version=1";
  mvc.perform(put(modify).header("Authorization",manager).contentType(type).content(answers.replace("Yes","No"))).andExpect(status().isOk());
  mvc.perform(put(modify).header("Authorization",other).contentType(type).content(answers)).andExpect(status().isConflict());
  mvc.perform(post(path+"?revision=4").header("Authorization",manager).contentType(type).content(answers)).andExpect(status().isForbidden());
  mvc.perform(post("/api/modules").header("Authorization",manager).contentType(type).content(choice)).andExpect(status().isForbidden());
  mvc.perform(put(base).header("Authorization",manager).contentType(type).content(definition.toString())).andExpect(status().isForbidden());
  try(var book=download(export,manager)){
   org.junit.jupiter.api.Assertions.assertEquals(3,book.getSheetAt(0).getLastRowNum());
  }
  definition.put("revision",4);
  mvc.perform(put(base).header("Authorization",other).contentType(type).content(definition.toString())).andExpect(status().isOk());
  mvc.perform(delete(base+"?revision=5").header("Authorization",other)).andExpect(status().isOk());
  mvc.perform(post(base+"/restore?revision=6").header("Authorization",other)).andExpect(status().isOk());
  mvc.perform(put("/api/modules/groups/rename").header("Authorization",other).contentType(type).content(
   json.writeValueAsString(java.util.Map.of("current","Partners","replacement","Services")))).andExpect(status().isOk());
  mvc.perform(get("/api/modules").header("Authorization",admin)).andExpect(jsonPath("$[0].menuGroup").value("Services"));
 }

 private org.apache.poi.xssf.usermodel.XSSFWorkbook download(String url,String token) throws Exception {
  var bytes=mvc.perform(get(url).header("Authorization",token)).andExpect(status().isOk()).andReturn().getResponse().getContentAsByteArray();
  return new org.apache.poi.xssf.usermodel.XSSFWorkbook(new java.io.ByteArrayInputStream(bytes));
 }
 private void checkExport(String url,String token,int count) throws Exception {
  try(var book=download(url,token)){
   var sheet=book.getSheetAt(0);
   org.junit.jupiter.api.Assertions.assertEquals(count,sheet.getLastRowNum());
   org.junit.jupiter.api.Assertions.assertEquals("Client",sheet.getRow(0).getCell(0).getStringCellValue());
   org.junit.jupiter.api.Assertions.assertEquals(3,book.getSheetAt(1).getLastRowNum());
   if(count>0){
    org.junit.jupiter.api.Assertions.assertEquals("2024-12-31",sheet.getRow(1).getCell(1).getLocalDateTimeCellValue().toLocalDate().toString());
    org.junit.jupiter.api.Assertions.assertTrue(sheet.getRow(1).getCell(2).getStringCellValue().contains("(#"));
   }
  }
 }
}
