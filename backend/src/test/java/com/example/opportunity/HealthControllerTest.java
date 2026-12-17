package com.example.opportunity;

import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.server.ResponseStatusException;
import static org.junit.jupiter.api.Assertions.*;

class HealthControllerTest {
 @Test void healthIsLoopbackOnlyAndReportsDatabaseFailure(){
  JdbcTemplate db=new JdbcTemplate(){int count=0;@Override public <T>T queryForObject(String sql,Class<T> type){if(count++>0)throw new DataAccessResourceFailureException("synthetic");return type.cast(1);}};
  var controller=new HealthController(db);var request=new MockHttpServletRequest();request.setRemoteAddr("127.0.0.1");
  assertEquals("UP",controller.health(request).get("status"));
  assertEquals(503,assertThrows(ResponseStatusException.class,()->controller.health(request)).getStatusCode().value());
  request.setRemoteAddr("192.0.2.1");
  assertEquals(404,assertThrows(ResponseStatusException.class,()->controller.health(request)).getStatusCode().value());
 }
}
