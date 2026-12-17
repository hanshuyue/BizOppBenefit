package com.example.opportunity;

import java.util.Set;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.Authentication;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

/** Record successful database mutations in the same transaction as the mutation. */
final class TransactionalAudit {
 static final String ATTRIBUTE = "transactional.audit.persisted";
 private TransactionalAudit() {}
 static void record(JdbcTemplate db, Authentication auth, String prefix) {
  if (!TransactionSynchronizationManager.isActualTransactionActive()) throw new IllegalStateException("Audit requires an active transaction");
  var attrs=RequestContextHolder.getRequestAttributes();
  if (!(attrs instanceof ServletRequestAttributes servlet)) throw new IllegalStateException("HTTP request required for audit");
  var request=servlet.getRequest();
  if(Boolean.TRUE.equals(request.getAttribute(ATTRIBUTE)))return;
  String path=request.getRequestURI(),method=request.getMethod();
  if(path.length()>200 || !(path.equals(prefix) || path.startsWith(prefix+"/")) || !path.matches("[A-Za-z0-9_./-]+") || !Set.of("POST","PUT","PATCH","DELETE").contains(method))throw new IllegalStateException("Invalid audit target");
  db.update("insert into operation_log(actor,actor_user_id,action,target,result_status) values(?,(select id from app_user where username=?),?,?,?)",auth.getName(),auth.getName(),method,path,200);
  request.setAttribute(ATTRIBUTE,true);
 }
}
