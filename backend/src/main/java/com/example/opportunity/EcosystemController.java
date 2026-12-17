package com.example.opportunity;

import java.util.*;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.Authentication;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/ecosystem")
class EcosystemController {
 private final JdbcTemplate db;
 EcosystemController(JdbcTemplate db){this.db=db;}
 record Form(@Size(max=50) String sourceNumber,@Size(max=100) String libraryLevel,@NotBlank @Size(max=300) String partnerName,@Size(max=100) String industry,@Size(max=1000) String scene,@Size(max=100) String contactName,@Size(max=100) String contactPhone,Integer version) {}
 private void admin(Authentication auth){if(auth.getAuthorities().stream().noneMatch(a->a.getAuthority().equals("ROLE_ADMIN")))throw new ResponseStatusException(HttpStatus.FORBIDDEN);}
 private void checkIndustry(Authentication auth,String industry){
  if(auth.getAuthorities().stream().anyMatch(a->a.getAuthority().equals("ROLE_ADMIN")))return;
  Integer n=db.queryForObject("select count(*) from user_industry ui join app_user u on u.id=ui.user_id where u.username=? and ui.industry=?",Integer.class,auth.getName(),industry);
  if(n==null || n==0)throw new ResponseStatusException(HttpStatus.FORBIDDEN,"无此行业修改权限");
 }
 @GetMapping Map<String,Object> list(@RequestParam(defaultValue="") @Size(max=100) String keyword,@RequestParam(defaultValue="") @Size(max=100) String industry,@RequestParam(defaultValue="1") int page,@RequestParam(defaultValue="20") int size){
  if(page<1 || size<1 || size>100 || page>100000) throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
  String pattern="%"+keyword.replace("!","!!").replace("%","!%").replace("_","!_")+"%";
  String where=" where (partner_name like ? escape '!' or scene like ? escape '!' or contact_name like ? escape '!')";
  var args=new ArrayList<Object>(List.of(pattern,pattern,pattern));
  if(!industry.isBlank()){where+=" and industry=?";args.add(industry);}
  Integer total=db.queryForObject("select count(*) from ecosystem_partner"+where,Integer.class,args.toArray());
  var pageArgs=new ArrayList<Object>(args);pageArgs.add(size);pageArgs.add((page-1)*size);
  var data=db.queryForList("select * from ecosystem_partner"+where+" order by id limit ? offset ?",pageArgs.toArray());
  return Map.of("total",total==null?0:total,"items",data);
 }
 @GetMapping("/industries") List<String> industries(){return db.queryForList("select distinct industry from ecosystem_partner where industry is not null and industry<>'' order by industry",String.class);}
 @PostMapping @Transactional Map<String,Object> create(Authentication auth,@Valid @RequestBody Form f){admin(auth);
  var key=new org.springframework.jdbc.support.GeneratedKeyHolder();
  db.update(con->{var p=con.prepareStatement("insert into ecosystem_partner(source_number,library_level,partner_name,industry,scene,contact_name,contact_phone) values(?,?,?,?,?,?,?)",new String[]{"id"});p.setString(1,f.sourceNumber());p.setString(2,f.libraryLevel());p.setString(3,f.partnerName());p.setString(4,f.industry());p.setString(5,f.scene());p.setString(6,f.contactName());p.setString(7,f.contactPhone());return p;},key);
  TransactionalAudit.record(db,auth,"/api/ecosystem");
  return db.queryForMap("select * from ecosystem_partner where id=?",Objects.requireNonNull(key.getKey()).longValue());
 }
 @PutMapping("/{id}") @Transactional Map<String,Object> update(Authentication auth,@PathVariable long id,@Valid @RequestBody Form f){
  var rows=db.queryForList("select industry from ecosystem_partner where id=?",id);
  if(rows.isEmpty())throw new ResponseStatusException(HttpStatus.NOT_FOUND);
  checkIndustry(auth,Objects.toString(rows.get(0).get("industry"),"")); checkIndustry(auth,f.industry());
  if(f.version()==null) throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
  int n=db.update("update ecosystem_partner set source_number=?,library_level=?,partner_name=?,industry=?,scene=?,contact_name=?,contact_phone=?,version=version+1,updated_at=CURRENT_TIMESTAMP where id=? and version=?",f.sourceNumber(),f.libraryLevel(),f.partnerName(),f.industry(),f.scene(),f.contactName(),f.contactPhone(),id,f.version());
  if(n==0)throw new ResponseStatusException(HttpStatus.CONFLICT,"记录不存在或已更新，请刷新"); TransactionalAudit.record(db,auth,"/api/ecosystem"); return db.queryForMap("select * from ecosystem_partner where id=?",id);
 }
 @DeleteMapping("/{id}") @Transactional void delete(Authentication auth,@PathVariable long id,@RequestParam int version){admin(auth); if(db.update("delete from ecosystem_partner where id=? and version=?",id,version)==0)throw new ResponseStatusException(HttpStatus.CONFLICT,"记录不存在或已更新，请刷新"); TransactionalAudit.record(db,auth,"/api/ecosystem");}
}
