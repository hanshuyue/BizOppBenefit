package com.example.opportunity;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.Duration;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import org.springframework.stereotype.Component;

/** Bounded per-process protection; a reverse proxy must also rate-limit by IP. */
@Component
class LoginAttemptLimiter {
 private record Attempts(int failures,long expiresAt) {}
 private final Clock clock;
 private final int maxFailures,maxEntries;
 private final long windowMillis;
 private final LinkedHashMap<String,Attempts> attempts=new LinkedHashMap<>(16,0.75f,true);

 LoginAttemptLimiter(){this(Clock.systemUTC(),5,Duration.ofMinutes(15),10000);}
 LoginAttemptLimiter(Clock clock,int maxFailures,Duration window,int maxEntries){
  if(maxFailures<1 || window.isZero() || window.isNegative() || maxEntries<1)throw new IllegalArgumentException("Invalid limiter configuration");
  this.clock=clock;this.maxFailures=maxFailures;this.windowMillis=window.toMillis();this.maxEntries=maxEntries;
 }
 private String key(String username){
  try{return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(username.getBytes(StandardCharsets.UTF_8)));}
  catch(NoSuchAlgorithmException e){throw new IllegalStateException(e);}
 }
 synchronized boolean isBlocked(String username){
  String key=key(username);Attempts value=attempts.get(key);
  if(value==null)return false;
  if(clock.millis()>=value.expiresAt()){attempts.remove(key);return false;}
  return value.failures()>=maxFailures;
 }
 synchronized void failed(String username){
  String key=key(username);long now=clock.millis();Attempts current=attempts.get(key);
  if(current==null || now>=current.expiresAt()){
   if(current==null && attempts.size()>=maxEntries){var it=attempts.keySet().iterator();it.next();it.remove();}
   attempts.put(key,new Attempts(1,now+windowMillis));
  }else attempts.put(key,new Attempts(Math.min(maxFailures,current.failures()+1),current.expiresAt()));
 }
 synchronized void succeeded(String username){attempts.remove(key(username));}
}
