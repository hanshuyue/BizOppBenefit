package com.example.opportunity;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.*;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.Authentication;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/calculator-limits")
class CalculatorLimitsController {
 private final JdbcTemplate db; private final ObjectMapper json;
 CalculatorLimitsController(JdbcTemplate db,ObjectMapper json){this.db=db;this.json=json;}
 private static Map<String,Object> defaults(){var m=new LinkedHashMap<String,Object>();m.put("itMargin",.03);m.put("overallMargin",.08);m.put("npvr",0);m.put("highNpvr",.12);m.put("irr",.04);m.put("ctShare",.10);m.put("payback",null);m.put("factor",.94);return m;}
 @GetMapping Map<String,Object> get(){var rows=db.queryForList("select settings from calculator_limits where id=1",String.class);if(rows.isEmpty())return defaults();try{return json.readValue(rows.get(0),new com.fasterxml.jackson.core.type.TypeReference<Map<String,Object>>(){});}catch(Exception e){throw new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR,"管控要求读取失败");}}
 @PutMapping @Transactional Map<String,Object> put(Authentication auth,@RequestBody Map<String,Object> input){
  if(auth.getAuthorities().stream().noneMatch(a->a.getAuthority().equals("ROLE_ADMIN")))throw new ResponseStatusException(HttpStatus.FORBIDDEN);
  var ranges=Map.of("itMargin",new double[]{-10,1},"overallMargin",new double[]{-10,1},"npvr",new double[]{-1,10},"highNpvr",new double[]{-1,10},"irr",new double[]{-.99,10},"ctShare",new double[]{0,1},"factor",new double[]{0,2});
  if(!input.keySet().equals(defaults().keySet()))throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"管控要求不完整");
  for(var e:ranges.entrySet()){Object v=input.get(e.getKey());if(!(v instanceof Number n)||!Double.isFinite(n.doubleValue())||n.doubleValue()<e.getValue()[0]||n.doubleValue()>e.getValue()[1])throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"管控要求数值无效");}
  Object p=input.get("payback");if(p!=null&&(!(p instanceof Number n)||!Double.isFinite(n.doubleValue())||n.doubleValue()<=0||n.doubleValue()>100))throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"回收期无效");
  try{String value=json.writeValueAsString(input);int n=db.update("update calculator_limits set settings=? where id=1",value);if(n==0)db.update("insert into calculator_limits(id,settings) values(1,?)",value);TransactionalAudit.record(db,auth,"/api/calculator-limits");return input;}catch(com.fasterxml.jackson.core.JsonProcessingException e){throw new ResponseStatusException(HttpStatus.BAD_REQUEST);}
 }
}
