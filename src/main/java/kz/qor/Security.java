package kz.qor;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.*;
import java.io.IOException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.annotation.*;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.core.userdetails.*;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.AnonymousAuthenticationFilter;
import org.springframework.web.filter.OncePerRequestFilter;

@Configuration
public class Security {
  public static class Principal extends User {
    public final long id;
    public final int version;

    public Principal(long id, String name, String hash, String role, boolean active, int version) {
      super(
          name,
          hash,
          active,
          true,
          true,
          true,
          java.util.List.of(
              new org.springframework.security.core.authority.SimpleGrantedAuthority(
                  "ROLE_" + role)));
      this.id = id;
      this.version = version;
    }
  }

  @Bean
  PasswordEncoder passwordEncoder() {
    return new BCryptPasswordEncoder();
  }

  @Bean
  UserDetailsService users(Db db) {
    return username -> {
      var found =
          db.manager.query(
              "SELECT * FROM users WHERE lower(username)=?",
              (r, n) ->
                  new Principal(
                      r.getLong("id"),
                      r.getString("username"),
                      r.getString("password_hash"),
                      r.getString("role"),
                      r.getBoolean("active"),
                      r.getInt("auth_version")),
              username.trim().toLowerCase(java.util.Locale.ROOT));
      if (found.isEmpty()) throw new UsernameNotFoundException("Account not found");
      return found.getFirst();
    };
  }

  @Bean
  ApplicationRunner bootstrap(
      Db db,
      PasswordEncoder encoder,
      @Value("${qor.manager-init}") String m,
      @Value("${qor.warehouse-init}") String w) {
    return args -> {
      if (m.length() < 6 || w.length() < 6)
        throw new IllegalArgumentException("Staff bootstrap passwords need 6 characters");
      db.manager.update(
          "INSERT INTO users(username,password_hash,full_name,role) SELECT ?,?,?,'MANAGER' WHERE"
              + " NOT EXISTS(SELECT 1 FROM users WHERE role='MANAGER') ON CONFLICT(username) DO"
              + " NOTHING",
          "manager",
          encoder.encode(m),
          "QOR Manager");
      db.manager.update(
          "INSERT INTO users(username,password_hash,full_name,role) SELECT ?,?,?,'WAREHOUSE' WHERE"
              + " NOT EXISTS(SELECT 1 FROM users WHERE role='WAREHOUSE') ON CONFLICT(username) DO"
              + " NOTHING",
          "warehouse",
          encoder.encode(w),
          "QOR Warehouse");
    };
  }

  @Bean
  SecurityFilterChain chain(HttpSecurity http, Db db) throws Exception {
    LoginThrottle throttle = new LoginThrottle(java.time.Clock.systemUTC());
    LoginThrottle perAddress = new LoginThrottle(java.time.Clock.systemUTC(), 80, 300000);
    http.addFilterBefore(
        new OncePerRequestFilter() {
          protected void doFilterInternal(
              HttpServletRequest req, HttpServletResponse res, FilterChain chain)
              throws ServletException, IOException {
            if ("POST".equals(req.getMethod())
                && req.getRequestURI().equals(req.getContextPath() + "/login")
                && (!perAddress.allow(req.getRemoteAddr())
                    || !throttle.allow(req.getParameter("username")))) {
              res.setHeader("Retry-After", "300");
              res.sendError(429);
              return;
            }
            chain.doFilter(req, res);
          }
        },
        org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter.class);
    http.authorizeHttpRequests(
        a ->
            a.requestMatchers("/manager", "/api/manager/**")
                .hasRole("MANAGER")
                .requestMatchers("/warehouse", "/api/warehouse/**")
                .hasRole("WAREHOUSE")
                .requestMatchers("/api/profile/**")
                .authenticated()
                .anyRequest()
                .permitAll());
    http.formLogin(
        f ->
            f.loginProcessingUrl("/login")
                .successHandler(
                    (req, res, auth) -> {
                      throttle.success(auth.getName());
                      db.manager.update(
                          "UPDATE users SET last_login=now() WHERE username=?", auth.getName());
                      var principal = (Principal) auth.getPrincipal();
                      var sid = java.util.UUID.randomUUID();
                      db.manager.update(
                          "INSERT INTO user_sessions(id,user_id,version) VALUES(?,?,?)",
                          sid,
                          principal.id,
                          principal.version);
                      req.getSession().setAttribute("qor.sid", sid);
                      db.event(auth.getName(), "LOGIN", "OK");
                      res.setContentType("application/json");
                      res.getWriter().write("{\"ok\":true}");
                    })
                .failureHandler(
                    (req, res, e) -> {
                      String login = req.getParameter("username");
                      String known = "anonymous";
                      if (login != null && login.trim().matches("[a-zA-Z0-9_.-]{3,80}")) {
                        var matches =
                            db.manager.queryForList(
                                "SELECT username FROM users WHERE lower(username)=?",
                                String.class,
                                login.trim().toLowerCase(java.util.Locale.ROOT));
                        if (!matches.isEmpty()) known = matches.getFirst();
                      }
                      db.event(known, "LOGIN_FAILED", "Authentication rejected");
                      res.sendError(401);
                    }));
    http.logout(
        l ->
            l.logoutUrl("/logout")
                .addLogoutHandler(
                    (req, res, auth) -> {
                      var session = req.getSession(false);
                      if (session != null && session.getAttribute("qor.sid") != null)
                        db.manager.update(
                            "UPDATE user_sessions SET revoked=true WHERE id=?",
                            session.getAttribute("qor.sid"));
                    })
                .logoutSuccessHandler((req, res, a) -> res.setStatus(204))
                .deleteCookies("JSESSIONID"));
    http.exceptionHandling(
        e ->
            e.authenticationEntryPoint((req, res, x) -> res.sendError(401))
                .accessDeniedHandler(
                    (req, res, x) -> {
                      var a = SecurityContextHolder.getContext().getAuthentication();
                      if (a != null && a.getPrincipal() instanceof Principal)
                        db.event(
                            a.getName(), "DENIED", req.getMethod() + " " + req.getRequestURI());
                      res.sendError(403);
                    }));
    http.headers(
        h ->
            h.contentSecurityPolicy(
                c ->
                    c.policyDirectives(
                        "default-src 'self'; img-src 'self' https: data:; style-src 'self';"
                            + " script-src 'self'; object-src 'none'; base-uri 'self';"
                            + " frame-ancestors 'none'; form-action 'self'")));
    http.addFilterBefore(
        new OncePerRequestFilter() {
          protected void doFilterInternal(
              HttpServletRequest req, HttpServletResponse res, FilterChain chain)
              throws ServletException, IOException {
            var a = SecurityContextHolder.getContext().getAuthentication();
            if (a != null && a.getPrincipal() instanceof Principal p) {
              var httpSession = req.getSession(false);
              Object sid = httpSession == null ? null : httpSession.getAttribute("qor.sid");
              var r =
                  db.manager.queryForList(
                      "SELECT u.active,u.auth_version FROM users u JOIN user_sessions s ON"
                          + " s.user_id=u.id WHERE u.id=? AND s.id=? AND NOT s.revoked",
                      p.id,
                      sid);
              if (!r.isEmpty())
                db.manager.update(
                    "UPDATE user_sessions SET last_seen=now() WHERE id=? AND"
                        + " last_seen<now()-interval '1 minute'",
                    sid);
              if (r.isEmpty()
                  || !Boolean.TRUE.equals(r.getFirst().get("active"))
                  || ((Number) r.getFirst().get("auth_version")).intValue() != p.version) {
                SecurityContextHolder.clearContext();
                var s = req.getSession(false);
                if (s != null) s.invalidate();
                if (req.getRequestURI().startsWith("/api/")) {
                  res.sendError(401);
                  return;
                }
              }
            }
            chain.doFilter(req, res);
          }
        },
        AnonymousAuthenticationFilter.class);
    return http.build();
  }
}
