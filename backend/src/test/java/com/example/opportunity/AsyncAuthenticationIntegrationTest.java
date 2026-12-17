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

@SpringBootTest(properties={"spring.datasource.url=jdbc:h2:mem:async_auth_test;MODE=MySQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1","APP_JWT_SECRET=test-secret-for-integration-tests-at-least-32-bytes","APP_BOOTSTRAP_PASSWORD=testpass123"})
@AutoConfigureMockMvc
class AsyncAuthenticationIntegrationTest {
 @Autowired MockMvc mvc;
 @Autowired ObjectMapper json;
 @Test void authenticatedAsyncResponseRetainsAuthentication() throws Exception {
  String body=mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON).content("{\"username\":\"admin\",\"password\":\"testpass123\"}"))
    .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
  String token="Bearer "+json.readTree(body).path("token").asText();
  var pending=mvc.perform(get("/api/opportunities/changes").header("Authorization",token)).andExpect(request().asyncStarted()).andReturn();
  mvc.perform(asyncDispatch(pending)).andExpect(status().isOk()).andExpect(jsonPath("$.cursor").isString());
  mvc.perform(get("/api/opportunities/changes")).andExpect(status().isUnauthorized());
 }
}
