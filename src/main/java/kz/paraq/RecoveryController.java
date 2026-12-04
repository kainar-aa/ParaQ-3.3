package kz.paraq;

import jakarta.servlet.http.HttpServletRequest;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.Principal;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

/** Public support requests, not an automatic password reset or proof of identity. */
@RestController
@RequestMapping("/api")
public class RecoveryController {
  private final JdbcTemplate db;
  private final PortalController portal;
  RecoveryController(JdbcTemplate db,PortalController portal){this.db=db;this.portal=portal;}
  private void need(boolean ok,HttpStatus status,String message){if(!ok)throw new ResponseStatusException(status,message);}
  private int count(String sql,Object... args){return db.queryForObject(sql,Integer.class,args);}
  private long admin(Principal p){
    need(p!=null,HttpStatus.UNAUTHORIZED,"Login required");
    var rows=db.queryForList("SELECT id FROM app_users WHERE username=? AND role='ADMIN' AND active=TRUE AND deleted_at IS NULL AND (banned_until IS NULL OR banned_until<CURRENT_TIMESTAMP)",p.getName());
    need(!rows.isEmpty(),HttpStatus.FORBIDDEN,"Admin only");return ((Number)rows.getFirst().get("id")).longValue();
  }
  private String hash(String value){try{return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8)));}catch(Exception e){throw new IllegalStateException(e);}}
  public record Request(String username,String contact,String note){}
  public record Ticket(String ticket){}
  @PostMapping("/auth/recovery/request") @Transactional
  public Map<String,Object> request(@RequestBody Request x,HttpServletRequest req){
    need(x!=null&&x.username()!=null&&x.username().trim().matches("[A-Za-z0-9_]{3,40}"),HttpStatus.BAD_REQUEST,"Enter a valid login");
    String login=x.username().trim().toLowerCase(Locale.ROOT),contact=x.contact()==null?"":x.contact().trim(),note=x.note()==null?"":x.note().trim();
    need(contact.length()>=5&&contact.length()<=180&&note.length()<=500,HttpStatus.BAD_REQUEST,"Contact is required; note limit is 500 characters");
    var session=req.getSession();long now=System.currentTimeMillis();Object last=session.getAttribute("paraq.recovery.last");
    need(!(last instanceof Long n)||now-n>=60000,HttpStatus.TOO_MANY_REQUESTS,"Please retry after one minute");
    // Never trust a forwarded IP supplied by the caller. No account lookup or account existence disclosure here.
    String source=hash(req.getRemoteAddr());Timestamp since=Timestamp.from(Instant.now().minusSeconds(3600));
    need(count("SELECT COUNT(*) FROM portal_recovery_requests WHERE source_hash=? AND created_at>=?",source,since)<40,HttpStatus.TOO_MANY_REQUESTS,"Too many requests; try later");
    need(count("SELECT COUNT(*) FROM portal_recovery_requests WHERE username=? AND created_at>=?",login,since)<3,HttpStatus.TOO_MANY_REQUESTS,"Too many requests; try later");
    String ticket=UUID.randomUUID().toString();
    db.update("INSERT INTO portal_recovery_requests(ticket,username,contact,note,source_hash) VALUES(?,?,?,?,?)",ticket,login,contact,note,source);
    session.setAttribute("paraq.recovery.last",now);return Map.of("ticket",ticket,"status","PENDING");
  }
  @PostMapping("/auth/recovery/status")
  public Map<String,Object> status(@RequestBody Ticket x){
    if(x==null||x.ticket()==null||!x.ticket().matches("[0-9a-fA-F-]{36}"))return Map.of("status","UNKNOWN");
    var rows=db.queryForList("SELECT closed_at FROM portal_recovery_requests WHERE ticket=?",x.ticket().toLowerCase(Locale.ROOT));
    return Map.of("status",rows.isEmpty()?"UNKNOWN":rows.getFirst().get("closed_at")==null?"PENDING":"CLOSED");
  }
  @GetMapping("/admin/recovery")
  public List<Map<String,Object>> list(Principal p){
    admin(p);return db.queryForList("""
      SELECT r.ticket,r.username,r.contact,r.note,r.created_at,r.closed_at,
             u.id AS user_id,u.full_name,u.phone AS registered_phone,u.email AS registered_email,u.role
      FROM portal_recovery_requests r LEFT JOIN app_users u ON u.username=r.username
       AND u.deleted_at IS NULL AND u.role IN ('READER','LIBRARIAN')
      ORDER BY CASE WHEN r.closed_at IS NULL THEN 0 ELSE 1 END,r.created_at DESC LIMIT 200
      """);
  }
  public record Resolve(boolean verified,String adminPassword,String newPassword){}
  @PostMapping("/admin/recovery/{ticket}/resolve") @Transactional
  public Map<String,Object> resolve(Principal p,@PathVariable String ticket,@RequestBody Resolve x){
    long aid=admin(p);need(x!=null&&x.verified(),HttpStatus.BAD_REQUEST,"Verify the account owner first");
    var rows=db.queryForList("SELECT username,closed_at FROM portal_recovery_requests WHERE ticket=? FOR UPDATE",ticket);
    need(!rows.isEmpty()&&rows.getFirst().get("closed_at")==null,HttpStatus.CONFLICT,"Request unavailable");
    var users=db.queryForList("SELECT id FROM app_users WHERE username=? AND deleted_at IS NULL AND role IN ('READER','LIBRARIAN')",rows.getFirst().get("username"));
    need(!users.isEmpty(),HttpStatus.CONFLICT,"No eligible account; close the request instead");
    long uid=((Number)users.getFirst().get("id")).longValue();
    portal.reset(p,uid,new PortalController.ResetPassword(x.adminPassword(),x.newPassword()));
    db.update("UPDATE portal_recovery_requests SET closed_at=CURRENT_TIMESTAMP,closed_by=? WHERE ticket=?",aid,ticket);
    return Map.of("ok",true);
  }
  @PostMapping("/admin/recovery/{ticket}/close") @Transactional
  public Map<String,Object> close(Principal p,@PathVariable String ticket){
    long aid=admin(p);db.update("UPDATE portal_recovery_requests SET closed_at=CURRENT_TIMESTAMP,closed_by=? WHERE ticket=? AND closed_at IS NULL",aid,ticket);return Map.of("ok",true);
  }
}
