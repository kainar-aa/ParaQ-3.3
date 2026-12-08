package kz.qor;

import static kz.qor.Api.*;

import jakarta.servlet.http.HttpServletRequest;
import java.security.SecureRandom;
import java.time.*;
import java.util.*;
import org.springframework.security.core.Authentication;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api")
class Recovery {
  private final Db db;
  private final PasswordEncoder passwords;
  private final LoginThrottle requests = new LoginThrottle(Clock.systemUTC());
  private final SecureRandom random = new SecureRandom();

  Recovery(Db db, PasswordEncoder passwords) {
    this.db = db;
    this.passwords = passwords;
  }

  @PostMapping("/recovery")
  Object start(@RequestBody Map<String, Object> b, HttpServletRequest req) {
    if (!requests.allow(req.getRemoteAddr()))
      throw new org.springframework.web.server.ResponseStatusException(
          org.springframework.http.HttpStatus.TOO_MANY_REQUESTS);
    String login = username(b);
    UUID id = UUID.randomUUID();
    db.manager.update(
        """
        INSERT INTO password_reset_requests(id,user_id,status,expires_at,version)
        SELECT ?,id,'PENDING',now()+interval '1 day',auth_version FROM users
        WHERE lower(username)=? AND active AND role='CUSTOMER'
        """,
        id,
        login);
    return Map.of("id", id);
  }

  @GetMapping("/manager/recovery")
  Object queue() {
    return db.manager.queryForList(
        """
        SELECT r.id,u.username,u.full_name,
          CASE WHEN r.status IN ('PENDING','APPROVED') AND r.expires_at<=now() THEN 'EXPIRED' ELSE r.status END status,
          r.reason,r.created_at FROM password_reset_requests r JOIN users u ON u.id=r.user_id ORDER BY r.created_at DESC LIMIT 150
        """);
  }

  @PostMapping("/manager/recovery/{id}")
  Object review(Authentication a, @PathVariable UUID id, @RequestBody Map<String, Object> b) {
    String reason = text(b, "reason", 300, true);
    boolean approve = Boolean.TRUE.equals(b.get("approve"));
    if (approve && !Boolean.TRUE.equals(b.get("verified"))) throw bad("verifyIdentity");
    return db.write(
        db.manager,
        actor(a),
        reason,
        () -> {
          String code =
              approve ? String.format(Locale.ROOT, "%08d", random.nextInt(100000000)) : null;
          var user =
              one(
                  db.manager,
                  """
                   UPDATE password_reset_requests r SET status=?,code_hash=?,reason=?,expires_at=now()+interval '15 minutes'
                   FROM users u WHERE r.id=? AND r.user_id=u.id AND u.active AND r.version=u.auth_version AND r.status='PENDING' AND r.expires_at>now() RETURNING r.user_id
                  """,
                  approve ? "APPROVED" : "REJECTED",
                  approve ? passwords.encode(code) : null,
                  reason,
                  id);
          db.manager.update(
              "INSERT INTO security_log(actor,action,detail) VALUES(?,?,?)",
              actor(a),
              approve ? "RESET_APPROVED" : "RESET_REJECTED",
              reason);
          db.manager.update(
              "INSERT INTO notifications(user_id,kind) VALUES(?,?)",
              user.get("user_id"),
              approve ? "RESET_APPROVED" : "RESET_REJECTED");
          return approve ? Map.of("code", code) : ok();
        });
  }

  @PostMapping("/recovery/{id}/complete")
  Object complete(@PathVariable UUID id, @RequestBody Map<String, Object> b) {
    String next = registrationPassword(b), code = text(b, "code", 16, true);
    boolean success =
        db.write(
            db.manager,
            "recovery",
            "Password recovery",
            () -> {
              var list =
                  db.manager.queryForList(
                      "SELECT * FROM password_reset_requests WHERE id=? AND status='APPROVED' FOR"
                          + " UPDATE",
                      id);
              if (list.isEmpty()) return false;
              var r = list.getFirst();
              if (!((java.sql.Timestamp) r.get("expires_at")).toInstant().isAfter(Instant.now())) {
                db.manager.update(
                    "UPDATE password_reset_requests SET status='EXPIRED',code_hash=NULL WHERE id=?",
                    id);
                return false;
              }
              if (!passwords.matches(code, (String) r.get("code_hash"))) {
                db.manager.update(
                    "UPDATE password_reset_requests SET attempts=attempts+1,status=CASE WHEN"
                        + " attempts>=4 THEN 'EXPIRED' ELSE status END,code_hash=CASE WHEN"
                        + " attempts>=4 THEN NULL ELSE code_hash END WHERE id=?",
                    id);
                return false;
              }
              int n =
                  db.manager.update(
                      "UPDATE users SET password_hash=?,auth_version=auth_version+1 WHERE id=? AND"
                          + " role='CUSTOMER' AND active AND auth_version=?",
                      passwords.encode(next),
                      r.get("user_id"),
                      r.get("version"));
              db.manager.update(
                  "UPDATE password_reset_requests SET status=?,code_hash=NULL WHERE id=?",
                  n == 1 ? "COMPLETED" : "EXPIRED",
                  id);
              if (n == 1)
                db.manager.update(
                    "INSERT INTO security_log(actor,action,detail)"
                        + " VALUES('recovery','RESET_COMPLETED',?)",
                    "#" + r.get("user_id"));
              return n == 1;
            });
    if (!success) throw bad("recoveryInvalid");
    return ok();
  }
}
