package com.example.opportunity;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.web.server.ResponseStatusException;
import static org.junit.jupiter.api.Assertions.*;

class BackupStatusTest {
 @Test void reportsFailureAndStaleBackupAndRestrictsAccess(@TempDir Path directory) throws Exception {
  Path path=directory.resolve("status.log"); Instant now=Instant.parse("2026-11-07T12:00:00Z");
  assertEquals("missing",BackupStatusController.read(path,directory,now).get("state"));
  String name="bizopp-20261107-100000-012345ab";
  Files.writeString(path,"2026-11-07T10:00:00Z SUCCESS "+name+"\n");
  assertEquals("missing_file",BackupStatusController.read(path,directory,now).get("state"));
  Files.writeString(directory.resolve(name+".sql"),"test"); Files.writeString(directory.resolve(name+".sql.sha256"),"test");
  assertEquals("missing_file",BackupStatusController.read(path,directory,now).get("state"));
  Files.writeString(directory.resolve(name+".settings.dpapi"),"test"); Files.writeString(directory.resolve(name+".settings.dpapi.sha256"),"test");
  assertEquals("success",BackupStatusController.read(path,directory,now).get("state"));
  assertEquals("stale",BackupStatusController.read(path,directory,now.plusSeconds(49*3600)).get("state"));
  Files.writeString(path,"2026-11-07T10:00:00Z SUCCESS "+name+"\n2026-11-07T11:00:00Z FAILED error\n");
  assertEquals("failed",BackupStatusController.read(path,directory,now).get("state"));
  var user=new UsernamePasswordAuthenticationToken("user",null,List.of(new SimpleGrantedAuthority("ROLE_CLIENT")));
  assertThrows(ResponseStatusException.class,()->new BackupStatusController(path.toString(),directory.toString(),true).status(user));
  var admin=new UsernamePasswordAuthenticationToken("admin",null,List.of(new SimpleGrantedAuthority("ROLE_ADMIN")));
  assertEquals("disabled",new BackupStatusController(path.toString(),directory.toString(),false).status(admin).get("state"));
 }
 @Test void checksBothFilesAndRejectsTampering(@TempDir Path directory) throws Exception {
  Path log=directory.resolve("status.log");
  String name="bizopp-20261107-100000-012345ab";
  Files.writeString(log,"2026-11-07T10:00:00Z SUCCESS "+name+"\n2026-11-07T11:00:00Z FAILED error\n");
  Path sql=directory.resolve(name+".sql"),settings=directory.resolve(name+".settings.dpapi");
  Files.writeString(sql,"synthetic database"); Files.writeString(settings,"synthetic settings");
  for(Path file:List.of(sql,settings)){
   String hash=java.util.HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(file)));
   Files.writeString(file.resolveSibling(file.getFileName()+".sha256"),hash);
  }
  var valid=BackupStatusController.verifyLatest(log,directory);
  assertEquals("match",valid.get("state")); assertEquals("2026-11-07T10:00:00Z",valid.get("lastSuccess"));
  Files.writeString(sql,"tampered database");
  var corrupted=BackupStatusController.verifyLatest(log,directory);
  assertEquals("failed",corrupted.get("state")); assertEquals("mismatch",corrupted.get("database")); assertEquals("match",corrupted.get("settings"));
  Files.writeString(settings.resolveSibling(settings.getFileName()+".sha256"),"invalid");
  assertEquals("invalid_hash",BackupStatusController.verifyLatest(log,directory).get("settings"));
  Files.delete(settings);
  assertEquals("missing",BackupStatusController.verifyLatest(log,directory).get("settings"));
  var user=new UsernamePasswordAuthenticationToken("user",null,List.of(new SimpleGrantedAuthority("ROLE_CLIENT")));
  assertThrows(ResponseStatusException.class,()->new BackupStatusController(log.toString(),directory.toString(),true).verify(user));
 }
}
