package com.example.opportunity;

import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

/** Loopback-only health endpoint; deployment proxy must not expose /internal. */
@RestController
class HealthController {
 private final JdbcTemplate db;
 HealthController(JdbcTemplate db){this.db=db;}
 @GetMapping("/internal/health") Map<String,String> health(jakarta.servlet.http.HttpServletRequest request){
  if(!java.util.Set.of("127.0.0.1","::1","0:0:0:0:0:0:0:1").contains(request.getRemoteAddr()))throw new ResponseStatusException(HttpStatus.NOT_FOUND);
  try { Integer value=db.queryForObject("select 1",Integer.class); if(value==null || value!=1)throw new IllegalStateException(); }
  catch(RuntimeException e){throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,"Service unavailable");}
  return Map.of("status","UP");
 }
}
