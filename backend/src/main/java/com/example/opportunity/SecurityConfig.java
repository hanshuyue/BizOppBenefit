package com.example.opportunity;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.*;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.annotation.PostConstruct;
import jakarta.servlet.DispatcherType;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.dao.DataAccessException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.server.ResponseStatusException;

@Configuration
class SecurityConfig {
    @Bean PasswordEncoder passwordEncoder() { return new BCryptPasswordEncoder(); }
    @Bean SecurityFilterChain security(HttpSecurity http, TokenFilter filter, JdbcTemplate db) throws Exception {
        return http.csrf(c -> c.disable()).sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
            .authorizeHttpRequests(a -> a.dispatcherTypeMatchers(DispatcherType.ERROR).permitAll().requestMatchers("/api/auth/login", "/api/auth/register", "/internal/health").permitAll().anyRequest().authenticated())
            .exceptionHandling(e -> e.authenticationEntryPoint((req,res,ex)->res.sendError(401)))
            .addFilterBefore(filter, UsernamePasswordAuthenticationFilter.class)
            .addFilterAfter(new OperationLogFilter(db), TokenFilter.class).build();
    }
}
@Component
class TokenService {
    private final JdbcTemplate db; private final ObjectMapper json; private final PasswordEncoder encoder;
    @Value("${APP_JWT_SECRET:}") String secret;
    @Value("${APP_BOOTSTRAP_PASSWORD:}") String bootstrapPassword;
    TokenService(JdbcTemplate db, ObjectMapper json, PasswordEncoder encoder) { this.db=db; this.json=json; this.encoder=encoder; }
    @PostConstruct void init() {
        if(secret.getBytes(StandardCharsets.UTF_8).length<32) throw new IllegalStateException("APP_JWT_SECRET must be at least 32 bytes");
        Integer n=db.queryForObject("select count(*) from app_user",Integer.class);
        if(n != null && n==0) {
            if(bootstrapPassword.isBlank()) throw new IllegalStateException("APP_BOOTSTRAP_PASSWORD is required for initial administrator");
            db.update("insert into app_user(username,display_name,password_hash,role,enabled) values(?,?,?,?,?)","admin","管理员",encoder.encode(bootstrapPassword),"ADMIN",true);
        }
    }
    String b64(byte[] b) { return Base64.getUrlEncoder().withoutPadding().encodeToString(b); }
    byte[] sign(String value) throws Exception { var m=Mac.getInstance("HmacSHA256"); m.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8),"HmacSHA256")); return m.doFinal(value.getBytes(StandardCharsets.UTF_8)); }
    String issue(long userId) {
        try {
            String sid=UUID.randomUUID().toString(); Instant expires=Instant.now().plus(8,ChronoUnit.HOURS);
            db.update("insert into login_session(id,user_id,expires_at) values(?,?,?)",sid,userId,java.sql.Timestamp.from(expires));
            String header=b64("{\"alg\":\"HS256\",\"typ\":\"JWT\"}".getBytes(StandardCharsets.UTF_8));
            String payload=b64(json.writeValueAsBytes(Map.of("sub",Long.toString(userId),"jti",sid,"exp",expires.getEpochSecond())));
            String signed=header+"."+payload; return signed+"."+b64(sign(signed));
        } catch(Exception e) { throw new IllegalStateException("Unable to issue token",e); }
    }
    Map<String,Object> verify(String token) {
        try {
            String[] p=token.split("\\."); if(p.length!=3 || !MessageDigest.isEqual(sign(p[0]+"."+p[1]),Base64.getUrlDecoder().decode(p[2]))) return null;
            var claims=json.readTree(Base64.getUrlDecoder().decode(p[1]));
            if(claims.path("exp").asLong()<=Instant.now().getEpochSecond()) return null;
            var rows=db.queryForList("select u.id,u.username,u.display_name,u.role from login_session s join app_user u on u.id=s.user_id where s.id=? and u.id=? and s.expires_at>? and u.enabled=?",claims.path("jti").asText(),Long.parseLong(claims.path("sub").asText()),java.sql.Timestamp.from(Instant.now()),true);
            return rows.size()==1?rows.get(0):null;
        } catch(DataAccessException e) { throw e; } catch(Exception e) { return null; }
    }
    void revoke(String token) {
        try { String[] p=token.split("\\."); if(verify(token)!=null) db.update("delete from login_session where id=?",json.readTree(Base64.getUrlDecoder().decode(p[1])).path("jti").asText()); }
        catch(Exception e) { throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"无效会话"); }
    }
}
@Component
class TokenFilter extends OncePerRequestFilter {
    private final TokenService tokens;
    TokenFilter(TokenService tokens) { this.tokens=tokens; }
    @Override protected boolean shouldNotFilterAsyncDispatch() { return false; }
    protected void doFilterInternal(HttpServletRequest req,HttpServletResponse res,FilterChain chain) throws java.io.IOException,ServletException {
        String auth=req.getHeader("Authorization");
        if(auth!=null && auth.startsWith("Bearer ")) {
            var user=tokens.verify(auth.substring(7));
            if(user!=null) SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(user.get("username"),null,List.of(new SimpleGrantedAuthority("ROLE_"+user.get("role")))));
        }
        chain.doFilter(req,res);
    }
}


