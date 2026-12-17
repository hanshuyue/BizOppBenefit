package com.example.opportunity;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.*;
import java.net.URI;
import java.net.http.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.time.Duration;
import java.util.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Service;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@Service
class ModelService {
 private final ObjectMapper json; private final Path file;
 private volatile Catalog catalog;
 record Settings(String baseUrl,String model,String apiKey) {}
 record Profile(String id,String name,String baseUrl,String model,String apiKey) {}
 record Catalog(String activeModelId,List<Profile> models) {}
 ModelService(ObjectMapper json,@Value("${MODEL_CONFIG_PATH:./data/deepseek.properties}") String path,@Value("${DEEPSEEK_BASE_URL:https://api.deepseek.com}") String base,@Value("${DEEPSEEK_MODEL_NAME:deepseek-flash}") String model,@Value("${DEEPSEEK_API_KEY:}") String key){
  this.json=json;this.file=Path.of(path);
  this.catalog=new Catalog("default",List.of(new Profile("default","默认模型",base,model,key)));
  if(Files.exists(file))try(var in=Files.newInputStream(file)){
   var properties=new Properties();properties.load(in);
   String saved=properties.getProperty("MODEL_CATALOG");
   if(saved!=null){
    Catalog loaded=json.readValue(saved,Catalog.class);
    if(loaded.models()==null||loaded.models().isEmpty()||loaded.models().stream().noneMatch(p->p.id().equals(loaded.activeModelId())))throw new IOException("Invalid model catalog");
    this.catalog=new Catalog(loaded.activeModelId(),List.copyOf(loaded.models()));
   }else this.catalog=new Catalog("default",List.of(new Profile("default","默认模型",properties.getProperty("DEEPSEEK_BASE_URL",base),properties.getProperty("DEEPSEEK_MODEL_NAME",model),properties.getProperty("DEEPSEEK_API_KEY",key))));
  }catch(IOException e){throw new IllegalStateException("无法读取模型配置",e);}
 }
 Settings get(){return active(catalog);}
 Catalog catalog(){return catalog;}
 Settings active(Catalog c){var p=c.models().stream().filter(x->x.id().equals(c.activeModelId())).findFirst().orElseThrow();return new Settings(p.baseUrl(),p.model(),p.apiKey());}
 synchronized void update(String base,String model,String suppliedKey) {
  var c=catalog;
  var profiles=c.models().stream().map(p->p.id().equals(c.activeModelId())?new Profile(p.id(),p.name(),base,model,suppliedKey):p).toList();
  updateCatalog(c.activeModelId(),profiles);
 }
 synchronized void updateCatalog(String activeModelId,List<Profile> profiles){
  if(profiles==null||profiles.isEmpty()||profiles.size()>30)throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"请配置 1 至 30 个模型");
  var ids=new HashSet<String>();var nextProfiles=new ArrayList<Profile>();
  for(var p:profiles){
   if(p==null||p.id()==null||!p.id().matches("[a-zA-Z0-9_-]{1,80}")||!ids.add(p.id())||p.name()==null||p.name().isBlank()||p.name().length()>100||p.name().chars().anyMatch(Character::isISOControl))throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"模型标识或显示名称无效");
   var previous=catalog.models().stream().filter(x->x.id().equals(p.id())).findFirst().orElse(null);
   var validated=validate(p.baseUrl(),p.model(),p.apiKey(),previous==null||!sameOrigin(previous.baseUrl(),p.baseUrl())?"":previous.apiKey());
   nextProfiles.add(new Profile(p.id(),p.name().trim(),validated.baseUrl(),validated.model(),validated.apiKey()));
  }
  if(!ids.contains(activeModelId))throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"请选择列表中的模型");
  var next=new Catalog(activeModelId,List.copyOf(nextProfiles));var settings=active(next);
  var properties=new Properties();properties.setProperty("DEEPSEEK_BASE_URL",settings.baseUrl());properties.setProperty("DEEPSEEK_MODEL_NAME",settings.model());properties.setProperty("DEEPSEEK_API_KEY",settings.apiKey());
  try {
   properties.setProperty("MODEL_CATALOG",json.writeValueAsString(next));
   Path parent=file.toAbsolutePath().getParent();Files.createDirectories(parent);Path tmp=Files.createTempFile(parent,"model-", ".tmp");
   try{try(var out=Files.newOutputStream(tmp)){properties.store(out,"Local model settings");}try{Files.move(tmp,file.toAbsolutePath(),StandardCopyOption.REPLACE_EXISTING,StandardCopyOption.ATOMIC_MOVE);}catch(AtomicMoveNotSupportedException ex){Files.move(tmp,file.toAbsolutePath(),StandardCopyOption.REPLACE_EXISTING);}}finally{Files.deleteIfExists(tmp);}
   catalog=next;
  } catch(IOException e){throw new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR,"保存模型设置失败");}
 }
 private Settings validate(String base,String model,String suppliedKey,String previousKey){
  base=base==null?"":base.trim().replaceAll("/+$","");model=model==null?"":model.trim();
  if(base.length()>500 || model.isBlank() || model.length()>150 || model.chars().anyMatch(Character::isISOControl) || suppliedKey!=null && (suppliedKey.length()>500 || suppliedKey.chars().anyMatch(Character::isISOControl))) throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"模型设置无效");
  try {var uri=URI.create(base);String host=uri.getHost();if(!"https".equalsIgnoreCase(uri.getScheme())||host==null||uri.getUserInfo()!=null||uri.getQuery()!=null||uri.getFragment()!=null||host.equalsIgnoreCase("localhost")||host.matches("[0-9.:]+"))throw new IllegalArgumentException();} catch(IllegalArgumentException e){throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"请输入有效的 HTTPS 接口地址");}
  String key=suppliedKey==null||suppliedKey.isBlank()?previousKey:suppliedKey.trim();if(key.isBlank())throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"请填写 API Key");
  return new Settings(base,model,key);
 }
 String chat(String prompt,boolean jsonMode){ return complete(get(),List.of(Map.of("role","user","content",prompt)),jsonMode,600,45); }
 record TestResult(String reply,long latencyMs,String model) {}
 TestResult testConnection(String prompt,String id,String baseUrl,String model,String suppliedKey){
  Settings target;
  if(baseUrl!=null&&!baseUrl.isBlank()){
   var previous=id==null?null:catalog.models().stream().filter(p->p.id().equals(id)).findFirst().orElse(null);
   String oldKey=previous!=null&&sameOrigin(previous.baseUrl(),baseUrl)?previous.apiKey():"";
   target=validate(baseUrl,model,suppliedKey,oldKey);
  }else{
   target=get();
  }
  long start=System.nanoTime();
  String reply=complete(target,List.of(Map.of("role","user","content",prompt)),false,600,45);
  long latencyMs=Math.max(1L,(System.nanoTime()-start)/1_000_000L);
  return new TestResult(reply,latencyMs,target.model());
 }
 Map<String,Object> activeSummary(){
  var c=catalog;
  var p=c.models().stream().filter(x->x.id().equals(c.activeModelId())).findFirst().orElseThrow();
  return Map.of("id",p.id(),"name",p.name(),"model",p.model(),"configured",!p.apiKey().isBlank());
 }
 com.fasterxml.jackson.databind.JsonNode chatJson(String prompt,int maxTokens){
  String raw=complete(get(),List.of(Map.of("role","user","content",prompt)),true,maxTokens,75);
  return extractJson(json,raw);
 }
 com.fasterxml.jackson.databind.JsonNode chatVisionJson(String prompt,String dataUrl,int maxTokens){
  var content=List.of(
   Map.of("type","text","text",prompt),
   Map.of("type","image_url","image_url",Map.of("url",dataUrl))
  );
  String raw=complete(get(),List.of(Map.of("role","user","content",content)),true,maxTokens,75);
  return extractJson(json,raw);
 }
 static com.fasterxml.jackson.databind.JsonNode extractJson(ObjectMapper mapper,String raw){
  if(raw==null||raw.isBlank())throw new ResponseStatusException(HttpStatus.BAD_GATEWAY,"模型返回内容为空，请重试或更换模型");
  String cleaned=raw.trim();
  if(cleaned.startsWith("```")){
   int firstNewline=cleaned.indexOf('\n');
   int lastFence=cleaned.lastIndexOf("```");
   if(firstNewline>0&&lastFence>firstNewline)cleaned=cleaned.substring(firstNewline+1,lastFence).trim();
  }
  try{return mapper.readTree(cleaned);}catch(Exception ignored){}
  int start=cleaned.indexOf('{'), end=cleaned.lastIndexOf('}');
  if(start>=0&&end>start){
   try{return mapper.readTree(cleaned.substring(start,end+1));}catch(Exception ignored){}
  }
  throw new ResponseStatusException(HttpStatus.BAD_GATEWAY,"模型未返回有效 JSON 格式，请重试或更换支持结构化输出的模型");
 }
 static boolean sameOrigin(String first,String second){
  try{var a=URI.create(first.trim());var b=URI.create(second.trim());return a.getScheme()!=null&&a.getHost()!=null&&a.getScheme().equalsIgnoreCase(b.getScheme())&&a.getHost().equalsIgnoreCase(b.getHost())&&(a.getPort()==-1?443:a.getPort())==(b.getPort()==-1?443:b.getPort());}catch(RuntimeException e){return false;}
 }
 Settings discoverySettings(String id,String base,String suppliedKey){
  var previous=catalog.models().stream().filter(p->p.id().equals(id)).findFirst().orElse(null);
  String oldKey=previous!=null&&sameOrigin(previous.baseUrl(),base)?previous.apiKey():"";
  return validate(base,"model-discovery",suppliedKey,oldKey);
 }
 List<String> availableModels(String id,String base,String suppliedKey){
  var config=discoverySettings(id,base,suppliedKey);
  try(var client=HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).followRedirects(HttpClient.Redirect.NEVER).build()){
   var request=HttpRequest.newBuilder(modelsEndpoint(config.baseUrl())).timeout(Duration.ofSeconds(20)).header("Authorization","Bearer "+config.apiKey()).header("Accept","application/json").GET().build();
   var response=client.send(request,HttpResponse.BodyHandlers.ofInputStream());
   try(var stream=response.body()){
    if(response.statusCode()!=200){String message=switch(response.statusCode()){
     case 401,403 -> "获取模型列表失败，请检查该服务商的 API Key 和访问权限";
     case 404,405,501 -> "该接口未提供模型列表，可手动填写模型名称";
     case 429 -> "模型服务请求过于频繁或额度不足，请稍后重试";
     default -> "获取模型列表失败，服务返回状态码 "+response.statusCode();
    };throw new ResponseStatusException(HttpStatus.BAD_GATEWAY,message);}
    byte[] bytes=stream.readNBytes(2*1024*1024+1);if(bytes.length>2*1024*1024)throw new ResponseStatusException(HttpStatus.BAD_GATEWAY,"模型列表过大，请使用更具体的接口或手动填写");
    return parseModels(json.readTree(bytes));
   }
  }catch(ResponseStatusException e){throw e;}catch(HttpTimeoutException e){throw new ResponseStatusException(HttpStatus.GATEWAY_TIMEOUT,"获取模型列表超时，请稍后重试或手动填写");}catch(InterruptedException e){Thread.currentThread().interrupt();throw new ResponseStatusException(HttpStatus.BAD_GATEWAY,"获取模型列表已中断");}catch(Exception e){throw new ResponseStatusException(HttpStatus.BAD_GATEWAY,"无法读取模型列表，请检查接口地址和网络，或手动填写模型名称");}
 }
 static URI modelsEndpoint(String base){
  String root=base.trim().replaceAll("/+$","");
  if(root.endsWith("/chat/completions"))root=root.substring(0,root.length()-"/chat/completions".length());
  return URI.create(root.endsWith("/models")?root:root+"/models");
 }
 static List<String> parseModels(com.fasterxml.jackson.databind.JsonNode root){
  var data=root==null?null:root.path("data");
  if(data==null||!data.isArray())throw new ResponseStatusException(HttpStatus.BAD_GATEWAY,"服务未返回标准模型列表，可手动填写模型名称");
  var names=new TreeSet<String>();
  for(var item:data){var value=item.path("id");if(!value.isTextual())continue;String name=value.asText().trim();if(!name.isBlank()&&name.length()<=150&&name.chars().noneMatch(Character::isISOControl))names.add(name);}
  if(names.size()>5000)throw new ResponseStatusException(HttpStatus.BAD_GATEWAY,"模型列表超过5000项，请手动填写具体模型名称");
  return List.copyOf(names);
 }
 private String complete(Settings config,List<Map<String,Object>> messages,boolean jsonMode,int maxTokens,int timeoutSeconds){
  if(config.apiKey().isBlank())throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,"请先配置 API Key");
  boolean multimodal=messages.stream().anyMatch(m->m.get("content") instanceof List<?>);
  try {var body=new LinkedHashMap<String,Object>();body.put("model",config.model());body.put("messages",messages);body.put("max_tokens",maxTokens);if(jsonMode)body.put("response_format",Map.of("type","json_object"));if(config.model().startsWith("deepseek-"))body.put("thinking",Map.of("type","disabled"));
   var client=HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).followRedirects(HttpClient.Redirect.NEVER).build();
   var result=send(client,config,body,timeoutSeconds);
   // Some compatible services reject JSON mode. Retry only that explicit protocol error.
   if(jsonMode&&(result.statusCode()==400||result.statusCode()==422)&&result.body().toLowerCase(Locale.ROOT).contains("response_format")){
    body.remove("response_format");result=send(client,config,body,timeoutSeconds);
   }
   if(result.statusCode()!=200){
    String lower=result.body()==null?"":result.body().toLowerCase(Locale.ROOT);
    if(multimodal&&(result.statusCode()==400||result.statusCode()==422)&&(lower.contains("image")||lower.contains("vision")||lower.contains("multimodal")||lower.contains("content"))){
     throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"当前配置的模型不支持图片识别，请在“大模型设置”中切换支持视觉识别的模型，或改用表格/文档/文本导入");
    }
    String message=switch(result.statusCode()){
     case 401,403 -> "模型服务认证失败，请管理员检查 API Key 和模型访问权限";
     case 404 -> "模型接口或模型不存在，请检查接口地址和模型名称";
     case 429 -> "模型服务额度不足或请求过于频繁，请稍后重试";
     default -> "模型服务返回状态码 "+result.statusCode()+"，请稍后重试";
    };throw new ResponseStatusException(HttpStatus.BAD_GATEWAY,message);
   }
   var choice=json.readTree(result.body()).path("choices").path(0);
   if(choice.path("finish_reason").asText().equals("length"))throw new ResponseStatusException(HttpStatus.BAD_GATEWAY,"模型输出被截断，请缩短资料或分段处理");
   if(choice.path("finish_reason").asText().equals("content_filter")||!choice.path("message").path("refusal").asText("").isBlank())throw new ResponseStatusException(HttpStatus.BAD_GATEWAY,"模型未能处理此资料，请核对内容或更换模型");
   var value=choice.path("message").path("content");var text=new StringBuilder();
   if(value.isTextual())text.append(value.asText());else if(value.isArray())for(var part:value)if(part.path("type").asText().equals("text"))text.append(part.path("text").asText());
   String content=text.toString().trim();if(content.isEmpty())throw new ResponseStatusException(HttpStatus.BAD_GATEWAY,"模型返回内容为空，请稍后重试或更换模型");return content;
  }catch(ResponseStatusException e){throw e;}catch(HttpTimeoutException e){throw new ResponseStatusException(HttpStatus.GATEWAY_TIMEOUT,"模型调用超时，请稍后重试");}catch(InterruptedException e){Thread.currentThread().interrupt();throw new ResponseStatusException(HttpStatus.BAD_GATEWAY,"模型调用已中断");}catch(Exception e){throw new ResponseStatusException(HttpStatus.BAD_GATEWAY,"无法连接模型服务，请检查地址、密钥和网络");}
 }
 private HttpResponse<String> send(HttpClient client,Settings config,Map<String,Object> body,int timeoutSeconds) throws IOException,InterruptedException {
  String base=config.baseUrl().replaceAll("/+$","");
  String endpoint=base.endsWith("/chat/completions")?base:base+"/chat/completions";
  var request=HttpRequest.newBuilder(URI.create(endpoint)).timeout(Duration.ofSeconds(timeoutSeconds)).header("Authorization","Bearer "+config.apiKey()).header("Content-Type","application/json").POST(HttpRequest.BodyPublishers.ofString(json.writeValueAsString(body),StandardCharsets.UTF_8)).build();
  return client.send(request,HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
 }

}
@RestController @RequestMapping("/api/model-settings")
class ModelSettingsController {
 static final String AUDIT_INTENT="model.settings.audit.intent";
 private final ModelService service; private final org.springframework.jdbc.core.JdbcTemplate db;
 ModelSettingsController(ModelService service,org.springframework.jdbc.core.JdbcTemplate db){this.service=service;this.db=db;}
 private void admin(Authentication auth){if(auth.getAuthorities().stream().noneMatch(a->a.getAuthority().equals("ROLE_ADMIN")))throw new ResponseStatusException(HttpStatus.FORBIDDEN);}
 record Input(String baseUrl,String model,String apiKey,String activeModelId,List<ModelService.Profile> models) {
  Input(String baseUrl,String model,String apiKey){this(baseUrl,model,apiKey,null,null);}
 }
 @GetMapping Map<String,Object> get(Authentication auth){admin(auth);var c=service.catalog();var s=service.active(c);return Map.of("baseUrl",s.baseUrl(),"model",s.model(),"hasKey",!s.apiKey().isBlank(),"activeModelId",c.activeModelId(),"models",c.models().stream().map(p->Map.of("id",p.id(),"name",p.name(),"baseUrl",p.baseUrl(),"model",p.model(),"hasKey",!p.apiKey().isBlank())).toList());}
 @PutMapping void put(Authentication auth,@RequestBody Input input,jakarta.servlet.http.HttpServletRequest request){
  admin(auth);
  if(org.springframework.transaction.support.TransactionSynchronizationManager.isActualTransactionActive())throw new IllegalStateException("Model audit intent requires an independent commit");
  var key=new org.springframework.jdbc.support.GeneratedKeyHolder();
  db.update(con->{var p=con.prepareStatement("insert into operation_log(actor,actor_user_id,action,target,result_status) values(?,(select id from app_user where username=?),?,?,?)",new String[]{"id"});p.setString(1,auth.getName());p.setString(2,auth.getName());p.setString(3,"PUT");p.setString(4,"/api/model-settings");p.setInt(5,102);return p;},key);
  request.setAttribute(AUDIT_INTENT,true);
  long id=Objects.requireNonNull(key.getKey(),"Missing audit ID").longValue();
  try { if(input.models()!=null)service.updateCatalog(input.activeModelId(),input.models());else service.update(input.baseUrl(),input.model(),input.apiKey()); }
  catch(RuntimeException e){
   int status=e instanceof ResponseStatusException response ? response.getStatusCode().value() : 500;
   try{finishAudit(id,status);}catch(RuntimeException auditError){org.slf4j.LoggerFactory.getLogger(ModelSettingsController.class).error("Could not finalize failed model settings audit",auditError);}
   throw e;
  }
  try{finishAudit(id,200);}catch(RuntimeException e){
   org.slf4j.LoggerFactory.getLogger(ModelSettingsController.class).error("Could not finalize model settings audit; settings may have changed",e);
   throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,"设置可能已保存，但操作记录未完成，请核对设置和操作记录");
  }
 }
 private void finishAudit(long id,int status){if(db.update("update operation_log set result_status=? where id=? and result_status=102",status,id)!=1)throw new IllegalStateException("Model audit intent missing");}
 record TestInput(@jakarta.validation.constraints.Size(max=2000) String prompt,@jakarta.validation.constraints.Size(max=80) String id,@jakarta.validation.constraints.Size(max=500) String baseUrl,@jakarta.validation.constraints.Size(max=150) String model,@jakarta.validation.constraints.Size(max=500) String apiKey) {}
 record AvailableInput(@jakarta.validation.constraints.NotBlank @jakarta.validation.constraints.Size(max=80) String id,@jakarta.validation.constraints.NotBlank @jakarta.validation.constraints.Size(max=500) String baseUrl,@jakarta.validation.constraints.Size(max=500) String apiKey) {}
 @PostMapping("/available-models") Map<String,Object> available(Authentication auth,@jakarta.validation.Valid @RequestBody AvailableInput input){admin(auth);return Map.of("models",service.availableModels(input.id(),input.baseUrl(),input.apiKey()));}
 @ExceptionHandler(ResponseStatusException.class) org.springframework.http.ResponseEntity<Map<String,String>> failure(ResponseStatusException e){return org.springframework.http.ResponseEntity.status(e.getStatusCode()).body(Map.of("message",Objects.toString(e.getReason(),"模型设置请求失败")));}
 @PostMapping("/test") Map<String,Object> test(Authentication auth,@jakarta.validation.Valid @RequestBody(required=false) TestInput input){
  admin(auth);
  String prompt=input==null||input.prompt()==null||input.prompt().isBlank()?"请只回复：连接成功":input.prompt().trim();
  var result=input!=null&&input.baseUrl()!=null&&!input.baseUrl().isBlank()
   ? service.testConnection(prompt,input.id(),input.baseUrl(),input.model(),input.apiKey())
   : service.testConnection(prompt,null,null,null,null);
  return Map.of("reply",result.reply(),"latencyMs",result.latencyMs(),"model",result.model());
 }
}
