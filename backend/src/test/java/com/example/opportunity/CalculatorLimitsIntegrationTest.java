package com.example.opportunity;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
@SpringBootTest(properties={"spring.datasource.url=jdbc:h2:mem:calculator_test;MODE=MySQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1","APP_JWT_SECRET=test-secret-for-integration-tests-at-least-32-bytes","APP_BOOTSTRAP_PASSWORD=testpass123"})
@AutoConfigureMockMvc
class CalculatorLimitsIntegrationTest {
 @Autowired MockMvc mvc; @Autowired ObjectMapper json; @Autowired JdbcTemplate db; @Autowired PasswordEncoder passwords;
 String login(String name) throws Exception {var response=mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(java.util.Map.of("username",name,"password","testpass123")))).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();return "Bearer "+json.readTree(response).get("token").asText();}
 @Test void limitsAreSharedAndOnlyAdminCanChangeThem() throws Exception {
  db.update("insert into app_user(username,display_name,password_hash,role,enabled) values(?,?,?,?,?)","calc-user","用户",passwords.encode("testpass123"),"CLIENT",true);
  String admin=login("admin"), user=login("calc-user");
  String body="{\"itMargin\":0.2,\"overallMargin\":0.08,\"npvr\":0,\"highNpvr\":0.12,\"irr\":0.04,\"ctShare\":0.1,\"payback\":null,\"factor\":0.94}";
  mvc.perform(put("/api/calculator-limits").header("Authorization",user).contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isForbidden());
  mvc.perform(put("/api/calculator-limits").header("Authorization",admin).contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isOk());
  mvc.perform(get("/api/calculator-limits").header("Authorization",user)).andExpect(status().isOk()).andExpect(jsonPath("$.itMargin").value(0.2));
  mvc.perform(put("/api/calculator-limits").header("Authorization",admin).contentType(MediaType.APPLICATION_JSON).content(body.replace("0.2","2.0"))).andExpect(status().isBadRequest());
  mvc.perform(get("/api/calculator-limits").header("Authorization",user)).andExpect(jsonPath("$.itMargin").value(0.2));
 }
}
