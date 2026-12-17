package com.example.opportunity;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.LinkOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.Map;
import java.util.HexFormat;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/backup-status")
class BackupStatusController {
 private final Path log, directory; private final boolean enabled;
 BackupStatusController(@Value("${app.backup-status-path:./data/backup-status.log}") String path,@Value("${app.backup-directory:../数据库备份/自动备份}") String directory,@Value("${app.backup-status-enabled:true}") boolean enabled) { log=Path.of(path); this.directory=Path.of(directory); this.enabled=enabled; }
 @GetMapping Map<String,String> status(Authentication auth) {
  requireAdmin(auth);
  if(!enabled)return Map.of("state","disabled","lastSuccess","");
  return read(log,directory,Instant.now());
 }
 @GetMapping("/verify") Map<String,String> verify(Authentication auth) {
  requireAdmin(auth);
  if(!enabled)return Map.of("state","disabled","lastSuccess","");
  return verifyLatest(log,directory);
 }
 private static void requireAdmin(Authentication auth) {
  if(auth==null || auth.getAuthorities().stream().noneMatch(a->a.getAuthority().equals("ROLE_ADMIN")))throw new ResponseStatusException(HttpStatus.FORBIDDEN);
 }
 private record Backup(String time,String name) {}
 private static Backup latestSuccess(Path path) throws IOException {
  Backup latest=null;
  try(var lines=Files.lines(path,StandardCharsets.UTF_8)) {
   var it=lines.iterator();
   while(it.hasNext()) {
    String[] parts=it.next().split(" ",3);
    if(parts.length!=3 || !parts[1].equals("SUCCESS") || !parts[2].matches("bizopp-[0-9]{8}-[0-9]{6}-[0-9a-f]{8}"))continue;
    try { OffsetDateTime.parse(parts[0]); latest=new Backup(parts[0],parts[2]); } catch(java.time.format.DateTimeParseException ignored) { }
   }
  } catch(java.io.UncheckedIOException e) { throw e.getCause(); }
  return latest;
 }
 static Map<String,String> verifyLatest(Path log,Path directory) {
  try {
   if(!Files.isRegularFile(log,LinkOption.NOFOLLOW_LINKS))return Map.of("state","missing","lastSuccess","");
   Backup backup=latestSuccess(log);
   if(backup==null)return Map.of("state","missing","lastSuccess","");
   String database=verifyFile(directory.resolve(backup.name()+".sql"));
   String settings=verifyFile(directory.resolve(backup.name()+".settings.dpapi"));
   return Map.of("state",database.equals("match") && settings.equals("match") ? "match" : "failed","database",database,"settings",settings,"lastSuccess",backup.time());
  } catch(IOException | SecurityException e) { return Map.of("state","unavailable","lastSuccess",""); }
 }
 private static String verifyFile(Path file) throws IOException {
  Path manifest=file.resolveSibling(file.getFileName()+".sha256");
  if(!Files.isRegularFile(file,LinkOption.NOFOLLOW_LINKS) || !Files.isRegularFile(manifest,LinkOption.NOFOLLOW_LINKS))return "missing";
  if(Files.size(manifest)>256)return "invalid_hash";
  String expected=Files.readString(manifest,StandardCharsets.US_ASCII).trim();
  if(!expected.matches("(?i)[0-9a-f]{64}"))return "invalid_hash";
  BasicFileAttributes before=Files.readAttributes(file,BasicFileAttributes.class,LinkOption.NOFOLLOW_LINKS);
  if(before.size()>1024L*1024*1024)return "too_large";
  MessageDigest digest;
  try { digest=MessageDigest.getInstance("SHA-256"); } catch(NoSuchAlgorithmException e) { throw new IllegalStateException(e); }
  try(var in=Files.newInputStream(file)) { byte[] buffer=new byte[65536]; int n; while((n=in.read(buffer))!=-1)digest.update(buffer,0,n); }
  BasicFileAttributes after=Files.readAttributes(file,BasicFileAttributes.class,LinkOption.NOFOLLOW_LINKS);
  if(before.size()!=after.size() || !before.lastModifiedTime().equals(after.lastModifiedTime()) || !java.util.Objects.equals(before.fileKey(),after.fileKey()))return "changed";
  return MessageDigest.isEqual(HexFormat.of().parseHex(expected),digest.digest()) ? "match" : "mismatch";
 }
 static Map<String,String> read(Path path,Path directory,Instant now) {
  if(!Files.exists(path))return Map.of("state","missing","lastSuccess","");
  String lastSuccess="",latestState="",lastName="";
  try(var lines=Files.lines(path,StandardCharsets.UTF_8)) {
   var it=lines.iterator();
   while(it.hasNext()) {
    String[] parts=it.next().split(" ",3);
    if(parts.length<2 || !(parts[1].equals("SUCCESS") || parts[1].equals("FAILED")))continue;
    try { OffsetDateTime.parse(parts[0]); } catch(Exception ignored) { continue; }
    latestState=parts[1];
    if(parts[1].equals("SUCCESS")){lastSuccess=parts[0];lastName=parts.length==3 ? parts[2] : "";}
   }
  } catch(IOException | java.io.UncheckedIOException e) { return Map.of("state","unavailable","lastSuccess",""); }
  if(latestState.isEmpty())return Map.of("state","missing","lastSuccess","");
  if(latestState.equals("FAILED"))return Map.of("state","failed","lastSuccess",lastSuccess);
  if(!lastName.matches("bizopp-[0-9]{8}-[0-9]{6}-[0-9a-f]{8}") || !Files.isRegularFile(directory.resolve(lastName+".sql")) || !Files.isRegularFile(directory.resolve(lastName+".sql.sha256")) || !Files.isRegularFile(directory.resolve(lastName+".settings.dpapi")) || !Files.isRegularFile(directory.resolve(lastName+".settings.dpapi.sha256")))return Map.of("state","missing_file","lastSuccess",lastSuccess);
  Instant last=OffsetDateTime.parse(lastSuccess).toInstant();
  return Map.of("state",Duration.between(last,now).compareTo(Duration.ofHours(48))>0 ? "stale" : "success","lastSuccess",lastSuccess);
 }
}
