package com.example.opportunity;

import java.io.IOException;
import java.util.List;
import java.util.Map;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.http.HttpStatus;

final class OperationLogFilter extends OncePerRequestFilter {
 private final JdbcTemplate db;
 OperationLogFilter(JdbcTemplate db){this.db=db;}
 @Override protected void doFilterInternal(HttpServletRequest request,HttpServletResponse response,FilterChain chain) throws ServletException,IOException {
  Authentication auth=SecurityContextHolder.getContext().getAuthentication();
  String path=request.getRequestURI(), method=request.getMethod();
  boolean write=List.of("POST","PUT","PATCH","DELETE").contains(method);
  boolean eligible=path.matches("/api/(opportunities|solutions|ecosystem|users|model-settings)(/.*)?") || path.matches("/api/auth/(password|avatar|logout)");
  boolean failed=false;
  try{chain.doFilter(request,response);}catch(IOException | ServletException | RuntimeException e){failed=true;throw e;}finally{
   boolean audited = (Boolean.TRUE.equals(request.getAttribute(TransactionalAudit.ATTRIBUTE)) && !failed && response.getStatus()<400) || Boolean.TRUE.equals(request.getAttribute(ModelSettingsController.AUDIT_INTENT));
   if(!audited && auth!=null && auth.isAuthenticated() && eligible && write && path.length()<=200 && path.matches("[A-Za-z0-9_./-]+")){
    try{db.update("insert into operation_log(actor,actor_user_id,action,target,result_status) values(?,(select id from app_user where username=?),?,?,?)",auth.getName(),auth.getName(),method,path,failed ? 500 : response.getStatus());}
    catch(Exception e){LoggerFactory.getLogger(OperationLogFilter.class).error("Failed to persist operation log",e);}
   }
  }
 }
}

@RestController
@RequestMapping("/api/operation-logs")
class OperationLogController {
 private final JdbcTemplate db;
 OperationLogController(JdbcTemplate db){this.db=db;}
 @GetMapping List<Map<String,Object>> list(Authentication auth,@RequestParam(defaultValue="") String actor,@RequestParam(defaultValue="0") int page) {
  if(auth.getAuthorities().stream().noneMatch(a->a.getAuthority().equals("ROLE_ADMIN")))throw new ResponseStatusException(HttpStatus.FORBIDDEN);
  if(actor.length()>80 || page<0 || page>100000)throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
  if(actor.isBlank())return db.queryForList("select l.id,l.actor,l.actor_user_id,l.action,l.target,l.result_status,l.created_at,u.display_name as actor_display_name from operation_log l left join app_user u on u.id=l.actor_user_id order by l.id desc limit 100 offset ?",page*100);
  return db.queryForList("select l.id,l.actor,l.actor_user_id,l.action,l.target,l.result_status,l.created_at,u.display_name as actor_display_name from operation_log l left join app_user u on u.id=l.actor_user_id where l.actor=? or u.display_name=? order by l.id desc limit 100 offset ?",actor.trim(),actor.trim(),page*100);
 }
}
