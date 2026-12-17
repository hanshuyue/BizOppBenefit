package com.example.opportunity;

import com.fasterxml.jackson.databind.*;
import com.sun.net.httpserver.HttpServer;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.web.server.ResponseStatusException;
import static org.junit.jupiter.api.Assertions.*;

class ModelDiscoveryTest {
 @TempDir Path dir;
 final ObjectMapper json=new ObjectMapper();HttpServer server;
 ModelService service(){return new ModelService(json,dir.resolve("models.properties").toString(),"https://example.com/v1","original-model","saved-secret");}
 @AfterEach void stop(){if(server!=null)server.stop(0);}
 @Test void savedKeysStayWithTheirServiceAndDiscoveryNeverSaves(){
  var service=service();
  assertEquals("saved-secret",service.discoverySettings("default","https://example.com/v1/chat/completions","").apiKey());
  assertEquals("saved-secret",service.discoverySettings("default"," https://example.com:443/v1 ","").apiKey());
  assertThrows(ResponseStatusException.class,()->service.discoverySettings("default","https://other.example.com/v1",""));
  assertThrows(ResponseStatusException.class,()->service.discoverySettings("new","https://example.com/v1",""));
  assertThrows(ResponseStatusException.class,()->service.discoverySettings("default","http://localhost/v1","new-secret"));
  assertThrows(ResponseStatusException.class,()->service.update("https://other.example.com/v1","new-model",""));
  assertEquals("original-model",service.get().model());assertFalse(Files.exists(dir.resolve("models.properties")));
 }
 @Test void onlyAdminsCanRequestModelsAndKeysNeverAppearInReply() throws Exception {
  var service=new ModelService(json,dir.resolve("empty").toString(),"https://example.com","model","saved-secret"){
   @Override List<String> availableModels(String id,String base,String supplied){return List.of("model-a","model-b");}
  };
  var controller=new ModelSettingsController(service,null);
  var input=new ModelSettingsController.AvailableInput("default","https://example.com","");
  var admin=new UsernamePasswordAuthenticationToken("admin",null,List.of(new SimpleGrantedAuthority("ROLE_ADMIN")));
  var client=new UsernamePasswordAuthenticationToken("client",null,List.of(new SimpleGrantedAuthority("ROLE_CLIENT")));
  assertEquals(403,assertThrows(ResponseStatusException.class,()->controller.available(client,input)).getStatusCode().value());
  String reply=json.writeValueAsString(controller.available(admin,input));assertTrue(reply.contains("model-a"));assertFalse(reply.contains("saved-secret"));
 }
 ModelService httpService(int status,String body) throws Exception {
  server=HttpServer.create(new InetSocketAddress("127.0.0.1",0),0);
  server.createContext("/v1/models",exchange->{
   assertEquals("GET",exchange.getRequestMethod());assertEquals("Bearer synthetic-key",exchange.getRequestHeaders().getFirst("Authorization"));
   byte[] bytes=body.getBytes(StandardCharsets.UTF_8);exchange.sendResponseHeaders(status,bytes.length);try(var out=exchange.getResponseBody()){out.write(bytes);}
  });server.start();
  // Only transport tests replace credential validation to use a loopback HTTP server.
  return new ModelService(json,dir.resolve("empty").toString(),"https://example.com","model",""){
   @Override Settings discoverySettings(String id,String base,String key){return new Settings("http://127.0.0.1:"+server.getAddress().getPort()+"/v1/chat/completions/","unused","synthetic-key");}
  };
 }
 @Test void requestsCorrectEndpointDeduplicatesAndSortsModelIds() throws Exception {
  var service=httpService(200,"{\"data\":[{\"id\":\"z-model\"},{\"id\":\"a-model\"},{\"id\":\"a-model\"},{\"id\":7},{\"id\":\"\"}]}");
  assertEquals(List.of("a-model","z-model"),service.availableModels("default","ignored",""));
  assertEquals("https://example.com/v1/models",ModelService.modelsEndpoint("https://example.com/v1/").toString());
  assertEquals("https://example.com/models",ModelService.modelsEndpoint("https://example.com/chat/completions/").toString());
 }
 @Test void unsupportedEndpointHasActionableErrorWithoutProviderBody() throws Exception {
  var service=httpService(404,"synthetic-key debug-message");
  var error=assertThrows(ResponseStatusException.class,()->service.availableModels("default","ignored",""));
  assertTrue(error.getReason().contains("手动填写"));assertFalse(error.getReason().contains("synthetic-key"));
 }
 @Test void rejectsUnexpectedPayloadButAllowsEmptyList() throws Exception {
  assertThrows(ResponseStatusException.class,()->ModelService.parseModels(json.readTree("{\"models\":[]}")));
  assertTrue(ModelService.parseModels(json.readTree("{\"data\":[]}")).isEmpty());
 }
 @Test void draftConnectionTestRespectsOriginAndNeverSavesConfig() throws Exception {
  var service=service();
  // Cross-origin draft without a new key must be rejected before any network call.
  assertThrows(ResponseStatusException.class,()->service.testConnection("hello","default","https://other.example.com/v1","m",""));
  // Localhost HTTP draft must be rejected.
  assertThrows(ResponseStatusException.class,()->service.testConnection("hello","default","http://localhost:8080/v1","m","k"));
  assertFalse(Files.exists(dir.resolve("models.properties")));
 }
}
