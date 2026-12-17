package com.example.opportunity;

import java.io.IOException;
import java.util.*;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.Authentication;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

@RestController @RequestMapping("/api/solutions")
class SolutionController {
 private final JdbcTemplate db;
 private static final Set<String> INDUSTRIES=Set.of("党政","执法","交通","教育","医疗","工业能源","农商","金融","互联网");
 SolutionController(JdbcTemplate db){this.db=db;}
 private static String mobileImageName(byte[] data) {
  if(data.length>=8 && data[0]==(byte)0x89 && data[1]==0x50 && data[2]==0x4e && data[3]==0x47 && data[4]==0x0d && data[5]==0x0a && data[6]==0x1a && data[7]==0x0a) return "mobile-image.png";
  if(data.length>=3 && data[0]==(byte)0xff && data[1]==(byte)0xd8 && data[2]==(byte)0xff) return "mobile-image.jpg";
  throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"手机附件仅支持 JPG 或 PNG 图片");
 }
 private void checkIndustry(Authentication auth,String industry) {
  if(auth.getAuthorities().stream().anyMatch(a->a.getAuthority().equals("ROLE_ADMIN")))return;
  Integer count=db.queryForObject("select count(*) from user_industry ui join app_user u on u.id=ui.user_id where u.username=? and ui.industry=?",Integer.class,auth.getName(),industry);
  if(count==null || count==0)throw new ResponseStatusException(HttpStatus.FORBIDDEN,"无此行业修改权限");
 }
 @GetMapping List<Map<String,Object>> list(@RequestParam(defaultValue="") String keyword){
  if(keyword.length()>100)throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
  String p="%"+keyword.replace("!","!!").replace("%","!%").replace("_","!_")+"%";
  return db.queryForList("select s.id,s.code,s.name,s.keywords,s.category,s.industry,s.owner,u.display_name as owner_display_name,s.created_at,s.views,s.downloads,s.file_name,s.version,(select avg(r.score*1.0) from solution_rating r where r.solution_id=s.id) as rating,(select count(*) from solution_rating r where r.solution_id=s.id) as rating_count from solution s left join app_user u on u.username=s.owner where s.deleted=false and (s.name like ? escape '!' or s.code like ? escape '!' or s.keywords like ? escape '!') order by s.id desc",p,p,p);
 }
 @PostMapping @Transactional Map<String,Object> create(@RequestParam String code,@RequestParam String name,@RequestParam(defaultValue="") String keywords,@RequestParam String category,@RequestParam String industry,@RequestParam(required=false) MultipartFile file,@RequestParam(defaultValue="false") boolean mobileImage,Authentication auth) throws IOException {
  if(code.isBlank()||code.length()>80||name.isBlank()||name.length()>200||keywords.length()>500||!Set.of("项目","产品").contains(category)||!INDUSTRIES.contains(industry)) throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"请检查方案信息");
  checkIndustry(auth,industry);
  String filename=null,type=null; byte[] bytes=null;
  if(file!=null&&!file.isEmpty()) { if(file.getSize()>10*1024*1024)throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"文件不能超过10MB"); filename=(mobileImage ? "mobile-image" : Objects.requireNonNullElse(file.getOriginalFilename(),"文件")).replace('\\','/');filename=filename.substring(filename.lastIndexOf('/')+1);if(filename.length()>255||filename.isBlank())throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"文件名无效"); bytes=file.getBytes(); if(mobileImage)filename=mobileImageName(bytes); type="application/octet-stream"; }
  try {db.update("insert into solution(code,name,keywords,category,industry,owner,file_name,file_type,file_data) values(?,?,?,?,?,?,?,?,?)",code,name,keywords,category,industry,auth.getName(),filename,type,bytes);}catch(DuplicateKeyException e){throw new ResponseStatusException(HttpStatus.CONFLICT,"方案编号已存在");}
  TransactionalAudit.record(db,auth,"/api/solutions");
  return db.queryForMap("select id,code,name from solution where code=?",code);
 }
 @GetMapping("/{id}") @Transactional Map<String,Object> detail(@PathVariable long id){
  if(db.update("update solution set views=views+1 where id=? and deleted=false",id)==0)throw new ResponseStatusException(HttpStatus.NOT_FOUND);
  var item=db.queryForMap("select id,code,name,keywords,category,industry,owner,(select u.display_name from app_user u where u.username=solution.owner) as owner_display_name,created_at,views,downloads,file_name,(select avg(score*1.0) from solution_rating where solution_id=solution.id) as rating from solution where id=?",id);
  item.put("reviews",db.queryForList("select r.username,r.score,r.comment,r.updated_at,u.display_name as reviewer_display_name from solution_rating r left join app_user u on u.username=r.username where r.solution_id=? order by r.updated_at desc",id));return item;
 }
 record Review(@jakarta.validation.constraints.Min(1) @jakarta.validation.constraints.Max(5) int score,@jakarta.validation.constraints.Size(max=1000) String comment) {}
 @PostMapping("/{id}/reviews") @Transactional void review(@PathVariable long id,@jakarta.validation.Valid @RequestBody Review review,Authentication auth){
  if(db.queryForObject("select count(*) from solution where id=? and deleted=false",Integer.class,id)==0)throw new ResponseStatusException(HttpStatus.NOT_FOUND);
  int n=db.update("update solution_rating set score=?,comment=?,updated_at=CURRENT_TIMESTAMP where solution_id=? and username=?",review.score(),review.comment(),id,auth.getName());
  if(n==0)try{db.update("insert into solution_rating(solution_id,username,score,comment) values(?,?,?,?)",id,auth.getName(),review.score(),review.comment());}catch(DuplicateKeyException e){throw new ResponseStatusException(HttpStatus.CONFLICT,"请重试评价");}
  TransactionalAudit.record(db,auth,"/api/solutions");
 }
 @GetMapping("/{id}/file") @Transactional ResponseEntity<byte[]> file(@PathVariable long id,@RequestParam(defaultValue="false") boolean preview){
  var result=db.query("select file_name,file_data from solution where id=? and deleted=false",(rs,n)->{ var m=new HashMap<String,Object>();m.put("file_name",rs.getString("file_name"));m.put("file_data",rs.getBytes("file_data"));return m;},id);if(result.isEmpty()||result.get(0).get("file_data")==null)throw new ResponseStatusException(HttpStatus.NOT_FOUND,"暂无附件");
  var row=result.get(0);String name=(String)row.get("file_name");byte[] data=(byte[])row.get("file_data");
  MediaType type=MediaType.APPLICATION_OCTET_STREAM;
  if(preview){
   var content=SolutionPreview.read(name,data);
   type=content.type();
   data=content.bytes();
  }
  else db.update("update solution set downloads=downloads+1 where id=?",id);
  var disposition=(preview?ContentDisposition.inline():ContentDisposition.attachment()).filename(name,java.nio.charset.StandardCharsets.UTF_8).build();
  return ResponseEntity.ok().contentType(type).header(HttpHeaders.CONTENT_DISPOSITION,disposition.toString()).header("X-Content-Type-Options","nosniff").body(data);
 }
 private void requireManage(long id, Authentication auth, boolean deleting) {
  var users=db.queryForList("select owner,industry from solution where id=? and deleted=false",id);
  if(users.isEmpty())throw new ResponseStatusException(HttpStatus.NOT_FOUND);
  checkIndustry(auth,(String)users.get(0).get("industry"));
  if(deleting && !auth.getName().equals(users.get(0).get("owner")) && auth.getAuthorities().stream().noneMatch(a->a.getAuthority().equals("ROLE_ADMIN")))throw new ResponseStatusException(HttpStatus.FORBIDDEN);
 }
 @PutMapping("/{id}") @Transactional Map<String,Object> update(@PathVariable long id,@RequestParam String code,@RequestParam String name,@RequestParam(defaultValue="") String keywords,@RequestParam String category,@RequestParam String industry,@RequestParam int version,@RequestParam(required=false) MultipartFile file,@RequestParam(defaultValue="false") boolean mobileImage,Authentication auth) throws IOException {
  requireManage(id,auth,false);
  if(code.isBlank()||code.length()>80||name.isBlank()||name.length()>200||keywords.length()>500||!Set.of("项目","产品").contains(category)||!INDUSTRIES.contains(industry)) throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"请检查方案信息");
  checkIndustry(auth,industry);
  String filename=null; byte[] bytes=null;
  if(file!=null&&!file.isEmpty()) { if(file.getSize()>10*1024*1024)throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"文件不能超过10MB"); filename=(mobileImage ? "mobile-image" : Objects.requireNonNullElse(file.getOriginalFilename(),"文件")).replace('\\','/');filename=filename.substring(filename.lastIndexOf('/')+1);if(filename.length()>255||filename.isBlank())throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"文件名无效");bytes=file.getBytes(); if(mobileImage)filename=mobileImageName(bytes); }
  int n;
  try {
   if(bytes==null)n=db.update("update solution set code=?,name=?,keywords=?,category=?,industry=?,version=version+1 where id=? and version=? and deleted=false",code,name,keywords,category,industry,id,version);
   else n=db.update("update solution set code=?,name=?,keywords=?,category=?,industry=?,file_name=?,file_type=?,file_data=?,version=version+1 where id=? and version=? and deleted=false",code,name,keywords,category,industry,filename,"application/octet-stream",bytes,id,version);
  } catch(DuplicateKeyException e){throw new ResponseStatusException(HttpStatus.CONFLICT,"方案编号已存在");}
  if(n==0)throw new ResponseStatusException(HttpStatus.CONFLICT,"方案已被修改，请刷新");
  TransactionalAudit.record(db,auth,"/api/solutions");
  return db.queryForMap("select id,code,name,version from solution where id=?",id);
 }
 @PostMapping("/{id}/mobile-update") @Transactional Map<String,Object> mobileUpdate(@PathVariable long id,@RequestParam String code,@RequestParam String name,@RequestParam(defaultValue="") String keywords,@RequestParam String category,@RequestParam String industry,@RequestParam int version,@RequestParam(required=false) MultipartFile file,Authentication auth) throws IOException {
  return update(id,code,name,keywords,category,industry,version,file,true,auth);
 }
 @DeleteMapping("/{id}") @Transactional void delete(@PathVariable long id,@RequestParam int version,Authentication auth) {
  requireManage(id,auth,true);
  if(db.update("update solution set deleted=true,version=version+1 where id=? and version=? and deleted=false",id,version)==0)throw new ResponseStatusException(HttpStatus.CONFLICT,"方案已被修改，请刷新");
  TransactionalAudit.record(db,auth,"/api/solutions");
 }
}
