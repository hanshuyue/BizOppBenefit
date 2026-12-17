package com.example.opportunity;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.file.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.web.server.ResponseStatusException;
import static org.junit.jupiter.api.Assertions.*;

class ModelCatalogTest {
 @TempDir Path dir;
 private ModelService service(Path path){return new ModelService(new ObjectMapper(),path.toString(),"https://api.example.com","old-model","old-key");}
 @Test void preservesIndependentKeysAndSelectionAcrossRestart() throws Exception {
  Path path=dir.resolve("models.properties");var service=service(path);
  service.updateCatalog("second",List.of(new ModelService.Profile("default","原模型","https://api.example.com","first",""),new ModelService.Profile("second","第二模型","https://other.example.com/v1","second","second-key")));
  assertEquals("second-key",service.get().apiKey());
  service.updateCatalog("default",List.of(new ModelService.Profile("default","原模型","https://api.example.com","first",""),new ModelService.Profile("second","第二模型","https://other.example.com/v1","second","")));
  var restarted=service(path);
  assertEquals("old-key",restarted.get().apiKey());assertEquals("first",restarted.get().model());
  assertEquals("second-key",restarted.catalog().models().get(1).apiKey());
  // Existing single-model clients edit the active profile without losing other profiles.
  restarted.update("https://api.example.com","updated","");assertEquals(2,restarted.catalog().models().size());
  assertEquals("updated",service(path).get().model());
 }
 @Test void migratesLegacyProperties() throws Exception {
  Path path=dir.resolve("legacy.properties");var p=new Properties();p.setProperty("DEEPSEEK_BASE_URL","https://legacy.example.com");p.setProperty("DEEPSEEK_MODEL_NAME","legacy");p.setProperty("DEEPSEEK_API_KEY","legacy-key");
  try(var out=Files.newOutputStream(path)){p.store(out,"");}
  var service=service(path);assertEquals("legacy",service.get().model());assertEquals("legacy-key",service.get().apiKey());
 }
 @Test void rejectsInvalidCatalogWithoutChangingFileOrSharingKeys() throws Exception {
  Path path=dir.resolve("models.properties");var service=service(path);service.update("https://api.example.com","first","");byte[] before=Files.readAllBytes(path);
  var first=new ModelService.Profile("default","第一模型","https://api.example.com","first","");
  assertThrows(ResponseStatusException.class,()->service.updateCatalog("missing",List.of(first)));
  assertThrows(ResponseStatusException.class,()->service.updateCatalog("default",List.of(first,first)));
  assertThrows(ResponseStatusException.class,()->service.updateCatalog("new",List.of(first,new ModelService.Profile("new","新模型","https://other.example.com","new",""))));
  assertThrows(ResponseStatusException.class,()->service.updateCatalog("default",List.of(new ModelService.Profile("default","错误地址","http://localhost","first",""))));
  assertArrayEquals(before,Files.readAllBytes(path));assertEquals("first",service.get().model());
 }
 @Test void onlyAdminCanReadCatalogAndKeysAreNeverReturned() throws Exception {
  var service=service(dir.resolve("models.properties"));
  var controller=new ModelSettingsController(service,null);
  var admin=new org.springframework.security.authentication.UsernamePasswordAuthenticationToken("admin",null,List.of(new org.springframework.security.core.authority.SimpleGrantedAuthority("ROLE_ADMIN")));
  var user=new org.springframework.security.authentication.UsernamePasswordAuthenticationToken("user",null,List.of(new org.springframework.security.core.authority.SimpleGrantedAuthority("ROLE_CLIENT")));
  String response=new ObjectMapper().writeValueAsString(controller.get(admin));
  assertTrue(response.contains("activeModelId"));assertTrue(response.contains("hasKey"));assertFalse(response.contains("old-key"));assertFalse(response.contains("apiKey"));
  assertEquals(403,assertThrows(ResponseStatusException.class,()->controller.get(user)).getStatusCode().value());
 }

}
