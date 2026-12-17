package com.example.opportunity;

import java.util.List;
import java.util.Map;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.Authentication;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api")
class AccountController {
    private final JdbcTemplate db; private final TokenService tokens; private final PasswordEncoder encoder; private final LoginAttemptLimiter limiter; private final String dummyHash;
    AccountController(JdbcTemplate db,TokenService tokens,PasswordEncoder encoder,LoginAttemptLimiter limiter){this.db=db;this.tokens=tokens;this.encoder=encoder;this.limiter=limiter;this.dummyHash=encoder.encode("synthetic-login-timing-placeholder");}
    record Login(@NotBlank @Size(max=80) String username,@NotBlank @Size(max=128) String password) {}
    @PostMapping("/auth/login") @Transactional(noRollbackFor=ResponseStatusException.class) Map<String,Object> login(@Valid @RequestBody Login input) {
        if(limiter.isBlocked(input.username())) { auditLogin(input.username(),429); throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS,"登录尝试过于频繁，请稍后再试"); }
        var users=db.queryForList("select id,username,display_name,password_hash,role,enabled from app_user where username=? and deleted=false",input.username());
        String hash=users.isEmpty()?dummyHash:(String)users.get(0).get("password_hash");
        boolean matches=encoder.matches(input.password(),hash);
        if(users.isEmpty() || !DatabaseBoolean.isTrue(users.get(0).get("enabled")) || !matches) { limiter.failed(input.username()); auditLogin(input.username(),401); throw new ResponseStatusException(HttpStatus.UNAUTHORIZED,"账号或密码错误"); }
        var u=users.get(0); String token=tokens.issue(((Number)u.get("id")).longValue()); db.update("insert into operation_log(actor,actor_user_id,action,target,result_status) values(?,?,?,?,?)",input.username(),u.get("id"),"LOGIN","/api/auth/login",200); limiter.succeeded(input.username()); return Map.of("token",token,"username",u.get("username"),"role",u.get("role"),"displayName",u.get("display_name"));
    }
    private void auditLogin(String actor,int status) {
        try { db.update("insert into operation_log(actor,action,target,result_status) values(?,?,?,?)",actor,"LOGIN","/api/auth/login",status); }
        catch(Exception e) { org.slf4j.LoggerFactory.getLogger(AccountController.class).error("Failed to persist login audit",e); }
    }
    private void checkUsernameAvailable(String username) {
        Integer count=db.queryForObject("select count(*) from retired_username where username_lower=?",Integer.class,username.toLowerCase(java.util.Locale.ROOT));
        if(count!=null && count>0) throw new ResponseStatusException(HttpStatus.CONFLICT,"账号名不可使用，请更换账号");
    }
    record Registration(@NotBlank @Pattern(regexp="1[0-9]{10}") String username, @NotBlank @Size(max=100) String displayName, @NotBlank @Size(min=8,max=72) String password, List<@NotBlank @Size(max=40) String> industries, @NotBlank @Pattern(regexp="CLIENT|SUPPORT|SUPERVISOR") String role) {}
    @PostMapping("/auth/register") @Transactional void register(@Valid @RequestBody Registration u) {
        checkUsernameAvailable(u.username());
        if(u.industries()==null || u.industries().isEmpty()) throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"请选择行业");
        try { db.update("insert into app_user(username,display_name,password_hash,role,enabled,module_role_confirmed) values(?,?,?,?,?,false)",u.username(),u.displayName(),encoder.encode(u.password()),u.role(),true); }
        catch(DuplicateKeyException e) { throw new ResponseStatusException(HttpStatus.CONFLICT,"账号已存在"); }
        Long id=db.queryForObject("select id from app_user where username=?",Long.class,u.username());
        db.update("insert into user_account_event(user_id,actor,event_type) values(?,?,?)",id,u.username(),"SELF_REGISTERED");
        if(u.industries()!=null) for(String industry:u.industries().stream().distinct().toList()) db.update("insert into user_industry(user_id,industry) values(?,?)",id,industry);
    }
    @GetMapping("/auth/me") Map<String,Object> me(Authentication auth) {
        var u=db.queryForMap("select id,username,display_name,role from app_user where username=?",auth.getName());
        var industries=db.queryForList("select industry from user_industry where user_id=?",String.class,u.get("id"));
        String avatar=db.queryForObject("select avatar from app_user where username=?",String.class,auth.getName());
        return Map.of("username",u.get("username"),"displayName",u.get("display_name"),"role",u.get("role"),"industries",industries,"avatar",avatar==null?"":avatar);
    }
    @RequestMapping(value="/auth/avatar", method={RequestMethod.PUT, RequestMethod.POST}) @Transactional(rollbackFor=java.io.IOException.class) void avatar(@RequestParam("file") org.springframework.web.multipart.MultipartFile file, Authentication auth) throws java.io.IOException {
        if(file.isEmpty() || file.getSize()>2_000_000) throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"图片须小于2MB");
        byte[] data=file.getBytes();
        boolean png=data.length>=8 && data[0]==(byte)0x89 && data[1]==0x50 && data[2]==0x4e && data[3]==0x47;
        boolean jpeg=data.length>=3 && data[0]==(byte)0xff && data[1]==(byte)0xd8 && data[2]==(byte)0xff;
        if(!png && !jpeg) throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"仅支持 PNG 或 JPEG 图片");
        try(var in=javax.imageio.ImageIO.createImageInputStream(new java.io.ByteArrayInputStream(data))) {
            var readers=javax.imageio.ImageIO.getImageReaders(in);
            if(!readers.hasNext()) throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"图片无效");
            var reader=readers.next();
            try { reader.setInput(in,true,true); int w=reader.getWidth(0),h=reader.getHeight(0); if(w<1 || h<1 || (long)w*h>20_000_000) throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"图片尺寸过大");
                var source=reader.read(0); var image=new java.awt.image.BufferedImage(160,160,java.awt.image.BufferedImage.TYPE_INT_RGB); var g=image.createGraphics();
                try { g.setColor(java.awt.Color.WHITE); g.fillRect(0,0,160,160); g.setRenderingHint(java.awt.RenderingHints.KEY_INTERPOLATION,java.awt.RenderingHints.VALUE_INTERPOLATION_BILINEAR); int size=Math.min(w,h); g.drawImage(source,0,0,160,160,(w-size)/2,(h-size)/2,(w+size)/2,(h+size)/2,null); } finally { g.dispose(); }
                var out=new java.io.ByteArrayOutputStream(); javax.imageio.ImageIO.write(image,"jpg",out); db.update("update app_user set avatar=? where username=?","data:image/jpeg;base64,"+java.util.Base64.getEncoder().encodeToString(out.toByteArray()),auth.getName());
            } finally { reader.dispose(); }
        }
        TransactionalAudit.record(db,auth,"/api/auth/avatar");
    }
    @DeleteMapping("/auth/avatar") @Transactional void resetAvatar(Authentication auth) { db.update("update app_user set avatar=null where username=?",auth.getName()); TransactionalAudit.record(db,auth,"/api/auth/avatar"); }
    @PostMapping("/auth/logout") @Transactional void logout(@RequestHeader("Authorization") String token,Authentication auth) { if(token.startsWith("Bearer ")) tokens.revoke(token.substring(7)); TransactionalAudit.record(db,auth,"/api/auth/logout"); }
    record Password(@NotBlank String oldPassword,@NotBlank @Size(min=8,max=72) String newPassword) {}
    @PostMapping("/auth/password") @Transactional void password(Authentication auth,@Valid @RequestBody Password input) {
        var u=db.queryForMap("select id,password_hash from app_user where username=?",auth.getName());
        if(!encoder.matches(input.oldPassword(),(String)u.get("password_hash"))) throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"原密码错误");
        db.update("update app_user set password_hash=? where id=?",encoder.encode(input.newPassword()),u.get("id"));
        db.update("delete from login_session where user_id=?",u.get("id"));
        TransactionalAudit.record(db,auth,"/api/auth/password");
    }
    record NewUser(@NotBlank @Size(max=80) @Pattern(regexp="[A-Za-z0-9_.-]+") String username,@NotBlank @Size(max=100) String displayName,@NotBlank @Size(min=8,max=72) String password,@NotBlank @Pattern(regexp="CLIENT|SUPPORT|SUPERVISOR|ADMIN") String role,List<@NotBlank @Size(max=40) String> industries) {}
    private void admin(Authentication auth){if(auth.getAuthorities().stream().noneMatch(a->a.getAuthority().equals("ROLE_ADMIN"))) throw new ResponseStatusException(HttpStatus.FORBIDDEN);}
    @GetMapping("/users") List<Map<String,Object>> users(Authentication auth){admin(auth);return db.queryForList("select id,username,display_name,role,enabled,module_role_confirmed from app_user where deleted=false order by id");}
    @PostMapping("/users") @Transactional void create(Authentication auth,@Valid @RequestBody NewUser u){
        admin(auth); checkUsernameAvailable(u.username()); if("CLIENT".equals(u.role()) && (u.industries()==null || u.industries().isEmpty())) throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"客户经理需分配行业");
        try { db.update("insert into app_user(username,display_name,password_hash,role,enabled) values(?,?,?,?,?)",u.username(),u.displayName(),encoder.encode(u.password()),u.role(),true); }
        catch(DuplicateKeyException e){throw new ResponseStatusException(HttpStatus.CONFLICT,"账号已存在");}
        Long id=db.queryForObject("select id from app_user where username=?",Long.class,u.username());
        db.update("insert into user_account_event(user_id,actor,event_type) values(?,?,?)",id,auth.getName(),"ADMIN_CREATED");
        if(u.industries()!=null) for(String industry:u.industries().stream().distinct().toList()) db.update("insert into user_industry(user_id,industry) values(?,?)",id,industry);
        TransactionalAudit.record(db,auth,"/api/users");
    }
    @DeleteMapping("/users/{id}") @Transactional @ResponseStatus(HttpStatus.NO_CONTENT)
    void deleteUser(Authentication auth, @PathVariable long id) {
        admin(auth);
        var accounts = db.queryForList("""
                select id, username, role, enabled, deleted from app_user
                where id=? or username=? order by id for update
                """, id, auth.getName());
        var actor = accounts.stream().filter(row -> auth.getName().equals(row.get("username")))
                .findFirst().orElseThrow(() -> new ResponseStatusException(HttpStatus.FORBIDDEN));
        if (DatabaseBoolean.isTrue(actor.get("deleted")) || !DatabaseBoolean.isTrue(actor.get("enabled"))
                || !"ADMIN".equals(actor.get("role"))) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        }
        if (((Number) actor.get("id")).longValue() == id) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "不能删除当前登录账号");
        }
        int updated = db.update("update app_user set deleted=true, enabled=false where id=? and deleted=false", id);
        if (updated == 0) throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        db.update("delete from login_session where user_id=?", id);
        db.update("insert into user_account_event(user_id,actor,event_type) values(?,?,?)",
                id, auth.getName(), "ADMIN_DELETED");
        TransactionalAudit.record(db, auth, "/api/users/" + id);
    }

    @GetMapping("/users/deleted")
    List<Map<String,Object>> deletedUsers(Authentication auth) {
        admin(auth);
        return db.queryForList("select id,username,display_name,role,enabled from app_user where deleted=true order by id");
    }

    record OwnershipTransfer(@jakarta.validation.constraints.Positive long targetUserId) {}

    @PostMapping("/users/{id}/transfer-ownership") @Transactional
    Map<String,Integer> transferOwnership(Authentication auth, @PathVariable long id,
                                         @Valid @RequestBody OwnershipTransfer input) {
        admin(auth);
        if (id == input.targetUserId()) throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        var accounts = db.queryForList("""
                select id,username,role,enabled,deleted from app_user
                where id in (?,?) order by id for update
                """, id, input.targetUserId());
        var source = accounts.stream().filter(row -> ((Number) row.get("id")).longValue() == id)
                .findFirst().orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
        var target = accounts.stream().filter(row -> ((Number) row.get("id")).longValue() == input.targetUserId())
                .findFirst().orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
        if (DatabaseBoolean.isTrue(source.get("enabled")) || !DatabaseBoolean.isTrue(target.get("enabled"))
                || DatabaseBoolean.isTrue(target.get("deleted"))) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "交出账号须已停用，接收账号须已启用");
        }
        String previous = (String) source.get("username");
        String next = (String) target.get("username");
        var industries = db.queryForList("""
                select industry from opportunity where owner=? and deleted=false
                union select industry from solution where owner=? and deleted=false
                """, String.class, previous, previous);
        if (!"ADMIN".equals(target.get("role")) && !db.queryForList(
                "select industry from user_industry where user_id=?", String.class, input.targetUserId()).containsAll(industries)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "接收人缺少相关行业授权");
        }
        int opportunities = db.update("update opportunity set owner=?,version=version+1 where owner=? and deleted=false", next, previous);
        int solutions = db.update("update solution set owner=?,version=version+1 where owner=? and deleted=false", next, previous);
        if (opportunities + solutions > 0) {
            db.update("insert into user_account_event(user_id,actor,event_type) values(?,?,?)", id, auth.getName(), "OWNERSHIP_TRANSFERRED");
            db.update("insert into user_account_event(user_id,actor,event_type) values(?,?,?)", input.targetUserId(), auth.getName(), "OWNERSHIP_RECEIVED");
        }
        TransactionalAudit.record(db, auth, "/api/users");
        return Map.of("opportunities", opportunities, "solutions", solutions);
    }

    record IndustryUpdate(@NotEmpty List<@NotBlank @Size(max=40) String> industries) {}
    @GetMapping("/users/{id}/industries") List<String> industries(Authentication auth,@PathVariable long id) {
        admin(auth); Integer count=db.queryForObject("select count(*) from app_user where id=? and deleted=false",Integer.class,id);
        if(count==null || count==0) throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        return db.queryForList("select industry from user_industry where user_id=? order by industry",String.class,id);
    }
    @PutMapping("/users/{id}/industries") @Transactional void industries(Authentication auth,@PathVariable long id,@Valid @RequestBody IndustryUpdate input) {
        admin(auth); var user=db.queryForList("select role from app_user where id=? and deleted=false for update",id);
        if(user.isEmpty()) throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        if(!java.util.List.of("CLIENT","SUPPORT","SUPERVISOR").contains(user.get(0).get("role"))) throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"仅非管理员需要分配行业");
        var previous=db.queryForList("select industry from user_industry where user_id=? order by industry",String.class,id);
        var updated=input.industries().stream().distinct().sorted().toList();
        if(!previous.equals(updated)) {
            db.update("delete from user_industry where user_id=?",id);
            for(String industry:updated) db.update("insert into user_industry(user_id,industry) values(?,?)",id,industry);
            try {
                var json=new com.fasterxml.jackson.databind.ObjectMapper();
                db.update("insert into user_industry_change(user_id,actor,old_industries,new_industries) values(?,?,?,?)",id,auth.getName(),json.writeValueAsString(previous),json.writeValueAsString(updated));
            } catch(com.fasterxml.jackson.core.JsonProcessingException ex) { throw new IllegalStateException("无法记录行业授权变更",ex); }
        }
        TransactionalAudit.record(db,auth,"/api/users");
    }
    @GetMapping("/users/{id}/industry-history") List<Map<String,Object>> industryHistory(Authentication auth,@PathVariable long id) {
        admin(auth);
        Integer count=db.queryForObject("select count(*) from app_user where id=? and deleted=false",Integer.class,id);
        if(count==null || count==0) throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        return db.query("select actor,old_industries,new_industries,changed_at from user_industry_change where user_id=? order by id desc",(rs,n)->Map.of("actor",rs.getString("actor"),"old_industries",rs.getString("old_industries"),"new_industries",rs.getString("new_industries"),"changed_at",rs.getTimestamp("changed_at")),id);
    }
    record RoleUpdate(@NotBlank @Pattern(regexp="CLIENT|SUPPORT|SUPERVISOR|ADMIN") String role) {}
    @PutMapping("/users/{id}/role") @Transactional void updateRole(Authentication auth,@PathVariable long id,@Valid @RequestBody RoleUpdate input) {
        admin(auth);
        var users=db.queryForList("select username,role from app_user where id=? and deleted=false for update",id);
        if(users.isEmpty()) throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        var user=users.get(0);
        if(auth.getName().equals(user.get("username")) && !"ADMIN".equals(input.role())) throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"不能修改自己的管理员角色");
        if(!input.role().equals(user.get("role"))) {
            db.update("update app_user set role=?,module_role_confirmed=true where id=?",input.role(),id);
            db.update("insert into user_role_change(user_id,actor,old_role,new_role) values(?,?,?,?)",id,auth.getName(),user.get("role"),input.role());
            db.update("delete from login_session where user_id=?",id);
        }
        TransactionalAudit.record(db,auth,"/api/users");
    }
    @PutMapping("/users/{id}/confirm-module-role")
    @Transactional
    void confirmModuleRole(Authentication auth,@PathVariable long id,@Valid @RequestBody RoleUpdate input) {
        admin(auth);
        if(db.update("update app_user set module_role_confirmed=true where id=? and role=? and deleted=false and module_role_confirmed=false",id,input.role())!=1)
            throw new ResponseStatusException(HttpStatus.CONFLICT);
        db.update("insert into user_account_event(user_id,actor,event_type) values(?,?,?)",id,auth.getName(),"MODULE_ROLE_CONFIRMED");
        TransactionalAudit.record(db,auth,"/api/users");
    }
    @GetMapping("/users/{id}/role-history") List<Map<String,Object>> roleHistory(Authentication auth,@PathVariable long id) {
        admin(auth);
        Integer count=db.queryForObject("select count(*) from app_user where id=? and deleted=false",Integer.class,id);
        if(count==null || count==0) throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        return db.queryForList("select actor,old_role,new_role,changed_at from user_role_change where user_id=? order by id desc",id);
    }
    record ResetPassword(@NotBlank @Size(min=8,max=72) String newPassword) {}
    @PutMapping("/users/{id}/password") @Transactional void resetPassword(Authentication auth,@PathVariable long id,@Valid @RequestBody ResetPassword input) {
        admin(auth); int updated=db.update("update app_user set password_hash=? where id=? and deleted=false",encoder.encode(input.newPassword()),id);
        if(updated==0) throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        db.update("insert into user_account_event(user_id,actor,event_type) values(?,?,?)",id,auth.getName(),"PASSWORD_RESET");
        db.update("delete from login_session where user_id=?",id);
        TransactionalAudit.record(db,auth,"/api/users");
    }
    @GetMapping("/users/{id}/account-history") List<Map<String,Object>> accountHistory(Authentication auth,@PathVariable long id) {
        admin(auth);
        Integer count=db.queryForObject("select count(*) from app_user where id=?",Integer.class,id);
        if(count==null || count==0) throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        return db.queryForList("select actor,event_type,created_at from user_account_event where user_id=? order by id desc",id);
    }
    @PutMapping("/users/{id}/enabled") @Transactional void enabled(Authentication auth,@PathVariable long id,@RequestParam boolean value){
        admin(auth); var users=db.queryForList("select username,enabled from app_user where id=? and deleted=false for update",id);
        if(users.isEmpty()) throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        var user=users.get(0);
        if(auth.getName().equals(user.get("username"))&&!value) throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"不能禁用当前账号");
        boolean old=DatabaseBoolean.isTrue(user.get("enabled"));
        if(old!=value) {
            db.update("update app_user set enabled=? where id=?",value,id);
            db.update("insert into user_enabled_change(user_id,actor,old_enabled,new_enabled) values(?,?,?,?)",id,auth.getName(),old,value);
        }
        if(!value) db.update("delete from login_session where user_id=?",id);
        TransactionalAudit.record(db,auth,"/api/users");
    }
    @GetMapping("/users/{id}/enabled-history") List<Map<String,Object>> enabledHistory(Authentication auth,@PathVariable long id) {
        admin(auth);
        Integer count=db.queryForObject("select count(*) from app_user where id=? and deleted=false",Integer.class,id);
        if(count==null || count==0) throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        return db.queryForList("select actor,old_enabled,new_enabled,changed_at from user_enabled_change where user_id=? order by id desc",id);
    }
}

