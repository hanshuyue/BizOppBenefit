package com.example.opportunity;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class LoginAttemptLimiterTest {
 static final class MutableClock extends Clock {
  private Instant now=Instant.parse("2026-11-08T12:00:00Z");
  @Override public ZoneId getZone(){return ZoneOffset.UTC;}
  @Override public Clock withZone(ZoneId zone){return this;}
  @Override public Instant instant(){return now;}
  void advance(Duration value){now=now.plus(value);}
 }
 @Test void blocksExpiresResetsAndBoundsEntries(){
  var clock=new MutableClock();var limiter=new LoginAttemptLimiter(clock,2,Duration.ofMinutes(15),2);
  limiter.failed("user-a");assertFalse(limiter.isBlocked("user-a"));
  limiter.failed("user-a");assertTrue(limiter.isBlocked("user-a"));
  clock.advance(Duration.ofMinutes(15));assertFalse(limiter.isBlocked("user-a"));
  limiter.failed("user-a");limiter.failed("user-a");limiter.succeeded("user-a");assertFalse(limiter.isBlocked("user-a"));
  limiter.failed("user-a");limiter.failed("user-b");limiter.failed("user-c");
  assertFalse(limiter.isBlocked("user-a"));
  limiter.failed("user-b");assertTrue(limiter.isBlocked("user-b"));
 }
 @Test void concurrentFailuresAreCounted() throws Exception {
  var limiter=new LoginAttemptLimiter(Clock.systemUTC(),5,Duration.ofMinutes(15),100);
  var pool=java.util.concurrent.Executors.newFixedThreadPool(8);
  try {
   var tasks=java.util.stream.IntStream.range(0,40).<java.util.concurrent.Callable<Void>>mapToObj(i->()->{limiter.failed("same-user");return null;}).toList();
   for(var result:pool.invokeAll(tasks))result.get();
   assertTrue(limiter.isBlocked("same-user"));
  } finally {pool.shutdownNow();}
 }
}
