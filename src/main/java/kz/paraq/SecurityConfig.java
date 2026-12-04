package kz.paraq;

import java.util.Locale;
import java.time.LocalDateTime;
import java.io.IOException;
import java.util.Objects;
import jakarta.servlet.*;
import jakarta.servlet.http.*;
import org.springframework.context.annotation.*;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.authentication.DisabledException;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.core.userdetails.*;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.security.web.csrf.CookieCsrfTokenRepository;
import org.springframework.web.filter.OncePerRequestFilter;

@Configuration
public class SecurityConfig {
  private static final String PASSWORD_STAMP="paraq.auth.passwordStamp";
  @Bean PasswordEncoder encoder(){ return new BCryptPasswordEncoder(12); }
  @Bean UserDetailsService users(JdbcTemplate db){
    return username->{
      var rows=db.queryForList("SELECT username,password_hash,role,active,banned_until,deleted_at FROM app_users WHERE username=?",username.toLowerCase(Locale.ROOT));
      if(rows.isEmpty()) throw new UsernameNotFoundException("Account not found");
      var r=rows.get(0);
      if(!Boolean.TRUE.equals(r.get("active"))||r.get("deleted_at")!=null||
         (r.get("banned_until")!=null && ((java.sql.Timestamp)r.get("banned_until")).toLocalDateTime().isAfter(LocalDateTime.now())))
        throw new DisabledException("Account blocked");
      return User.withUsername((String)r.get("username")).password((String)r.get("password_hash"))
        .roles((String)r.get("role")).build();
    };
  }
  private static String passwordStamp(JdbcTemplate db,String username){
    var rows=db.queryForList("SELECT password_hash FROM app_users WHERE username=? AND active=TRUE AND deleted_at IS NULL AND (banned_until IS NULL OR banned_until<CURRENT_TIMESTAMP)",username);
    return rows.isEmpty()?null:(String)rows.getFirst().get("password_hash");
  }
  @Bean SecurityFilterChain security(HttpSecurity http,JdbcTemplate db) throws Exception {
    http.csrf(c->c.csrfTokenRepository(CookieCsrfTokenRepository.withHttpOnlyFalse()))
      .authorizeHttpRequests(a->a
        .requestMatchers("/","/index.html","/admin","/admin/","/librarian","/librarian/","/contact","/contact/","/portal.js","/portal.css","/app.js","/style.css","/story.js","/story.css","/passport.js","/passport.css","/favicon.ico","/favicon.png","/apple-touch-icon.png","/logo.png","/logo-256.png","/icon-192.png","/health","/error").permitAll()
        .requestMatchers(HttpMethod.GET,"/api/auth/csrf","/api/auth/me","/api/books","/api/books/*","/api/books/*/reviews").permitAll()
        .requestMatchers(HttpMethod.POST,"/api/auth/register","/api/auth/recovery/request","/api/auth/recovery/status").permitAll()
        .requestMatchers("/api/admin/**").hasRole("ADMIN")
        .requestMatchers("/api/staff/**").hasAnyRole("ADMIN","LIBRARIAN")
        .anyRequest().authenticated())
      .formLogin(f->f.loginProcessingUrl("/api/auth/login")
        .successHandler((q,s,x)->{q.getSession().setAttribute(PASSWORD_STAMP,passwordStamp(db,x.getName()));s.setContentType(MediaType.APPLICATION_JSON_VALUE);s.getWriter().write("{\"ok\":true}");})
        .failureHandler((q,s,x)->{s.setStatus(401);s.setCharacterEncoding("UTF-8");s.setContentType(MediaType.APPLICATION_JSON_VALUE);s.getWriter().write("{\"error\":\"Invalid username or password\"}");}))
      .logout(l->l.logoutUrl("/api/auth/logout")
        .logoutSuccessHandler((q,s,x)->{s.setContentType(MediaType.APPLICATION_JSON_VALUE);s.getWriter().write("{\"ok\":true}");}))
      .exceptionHandling(e->e
        .authenticationEntryPoint((q,s,x)->{s.setStatus(401);s.setContentType("application/json");s.getWriter().write("{\"error\":\"Login required\"}");})
        .accessDeniedHandler((q,s,x)->{s.setStatus(403);s.setContentType("application/json");s.getWriter().write("{\"error\":\"Access denied\"}");}));
    // Password hashes never enter responses. Existing authenticated sessions become invalid
    // on the next request after the password is changed or the account disabled.
    http.addFilterAfter(new OncePerRequestFilter(){
      @Override protected void doFilterInternal(HttpServletRequest req,HttpServletResponse res,FilterChain chain)throws ServletException,IOException{
        var auth=SecurityContextHolder.getContext().getAuthentication();var session=req.getSession(false);
        if(session!=null&&auth!=null&&auth.isAuthenticated()&&!(auth instanceof AnonymousAuthenticationToken)){
          String previous=(String)session.getAttribute(PASSWORD_STAMP);
          if(previous!=null&&!Objects.equals(previous,passwordStamp(db,auth.getName()))){
            session.invalidate();SecurityContextHolder.clearContext();
            res.setStatus(401);res.setContentType("application/json");res.getWriter().write("{\"error\":\"Session expired. Log in again.\"}");return;
          }
          // Sessions created before this upgrade have no stamp yet.
          if(previous==null){String stamp=passwordStamp(db,auth.getName());if(stamp!=null)session.setAttribute(PASSWORD_STAMP,stamp);}
        }
        chain.doFilter(req,res);
      }
    },UsernamePasswordAuthenticationFilter.class);
    return http.build();
  }
}
