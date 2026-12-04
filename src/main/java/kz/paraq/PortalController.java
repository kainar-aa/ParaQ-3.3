package kz.paraq;

import java.nio.charset.StandardCharsets;
import java.security.Principal;
import java.sql.Timestamp;
import java.time.*;
import java.util.*;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api")
public class PortalController {
  private final JdbcTemplate db;
  private final PasswordEncoder encoder;
  private static final ZoneId ALMATY=ZoneId.of("Asia/Almaty");
  public PortalController(JdbcTemplate db,PasswordEncoder encoder){this.db=db;this.encoder=encoder;}
  private static void need(boolean ok,HttpStatus code,String message){if(!ok)throw new ResponseStatusException(code,message);}
  private static long id(Object value){return ((Number)value).longValue();}
  private static java.sql.Date today(){return java.sql.Date.valueOf(LocalDate.now(ALMATY));}
  private int count(String sql,Object... args){Integer n=db.queryForObject(sql,Integer.class,args);return n==null?0:n;}
  private Map<String,Object> one(String sql,Object... args){var rows=db.queryForList(sql,args);need(!rows.isEmpty(),HttpStatus.NOT_FOUND,"Not found");return rows.getFirst();}
  private Map<String,Object> viewer(Principal p){
    need(p!=null,HttpStatus.UNAUTHORIZED,"Login required");
    var rows=db.queryForList("SELECT id,username,full_name,role,password_hash FROM app_users WHERE username=? AND active=TRUE AND deleted_at IS NULL AND (banned_until IS NULL OR banned_until<CURRENT_TIMESTAMP)",p.getName());
    need(!rows.isEmpty(),HttpStatus.FORBIDDEN,"Account disabled");return rows.getFirst();
  }
  private Map<String,Object> admin(Principal p){var u=viewer(p);need("ADMIN".equals(u.get("role")),HttpStatus.FORBIDDEN,"Admin only");return u;}
  private Map<String,Object> staff(Principal p){var u=viewer(p);need(List.of("ADMIN","LIBRARIAN").contains(u.get("role")),HttpStatus.FORBIDDEN,"Staff only");return u;}
  private void audit(long actor,String action,String type,long target,String detail){db.update("INSERT INTO audit_log(actor_id,action,subject_type,subject_id,detail) VALUES(?,?,?,?,?)",actor,action,type,target,detail);}
  private void notice(long uid,String kk,String ru,String en){db.update("INSERT INTO notifications(user_id,message_kk,message_ru,message_en) VALUES(?,?,?,?)",uid,kk,ru,en);}
  private boolean validPassword(String p){return p!=null&&p.length()>=6&&p.getBytes(StandardCharsets.UTF_8).length<=72;}

  public record ResetPassword(String adminPassword,String newPassword){}
  @PostMapping("/admin/accounts/{uid}/reset-password") @Transactional
  public Map<String,Object> reset(Principal p,@PathVariable long uid,@RequestBody ResetPassword x){
    var actor=admin(p);long aid=id(actor.get("id"));
    need(x!=null&&validPassword(x.newPassword())&&x.adminPassword()!=null,HttpStatus.BAD_REQUEST,"Password must be 6–72 bytes");
    need(encoder.matches(x.adminPassword(),(String)actor.get("password_hash")),HttpStatus.FORBIDDEN,"Incorrect admin password");
    var target=one("SELECT role,deleted_at,password_hash FROM app_users WHERE id=? FOR UPDATE",uid);
    need(uid!=aid&&target.get("deleted_at")==null&&List.of("READER","LIBRARIAN").contains(target.get("role")),HttpStatus.FORBIDDEN,"Only readers and librarians can be reset");
    need(!encoder.matches(x.newPassword(),(String)target.get("password_hash")),HttpStatus.BAD_REQUEST,"Choose a different password");
    db.update("UPDATE app_users SET password_hash=? WHERE id=?",encoder.encode(x.newPassword()),uid);
    audit(aid,"ADMIN_PASSWORD_RESET","USER",uid,"Password reset by administrator");
    notice(uid,"Құпиясөзіңіз әкімші арқылы өзгертілді.","Ваш пароль изменён администратором.","Your password was reset by an administrator.");
    return Map.of("ok",true);
  }
  public record LoginChange(String username,String currentPassword){}
  @PostMapping("/account/username") @Transactional
  public Map<String,Object> changeLogin(Principal p,@RequestBody LoginChange x,HttpServletRequest req){
    var u=viewer(p);long uid=id(u.get("id"));
    need(List.of("ADMIN","LIBRARIAN").contains(u.get("role")),HttpStatus.FORBIDDEN,"Staff only");
    need(x!=null&&x.username()!=null&&x.username().matches("[A-Za-z0-9_]{3,40}")&&x.currentPassword()!=null,HttpStatus.BAD_REQUEST,"Login: 3–40 letters, digits or underscore");
    need(encoder.matches(x.currentPassword(),(String)u.get("password_hash")),HttpStatus.FORBIDDEN,"Incorrect current password");
    String login=x.username().toLowerCase(Locale.ROOT);
    need(!login.equals(u.get("username")),HttpStatus.BAD_REQUEST,"Choose another login");
    need(count("SELECT COUNT(*) FROM app_users WHERE username=?",login)==0,HttpStatus.CONFLICT,"Login already used");
    try{db.update("UPDATE app_users SET username=? WHERE id=?",login,uid);}catch(DuplicateKeyException e){throw new ResponseStatusException(HttpStatus.CONFLICT,"Login already used");}
    audit(uid,"USERNAME_CHANGE","USER",uid,"Login changed");
    if(req.getSession(false)!=null)req.getSession(false).invalidate();SecurityContextHolder.clearContext();
    return Map.of("ok",true,"relogin",true);
  }

  // Personal messages: readers can contact staff, librarians can contact readers/admin,
  // administrators can contact readers/librarians. Reader-to-reader messaging is disallowed.
  private List<String> roles(Object role){return switch(String.valueOf(role)){case "ADMIN"->List.of("READER","LIBRARIAN");case "LIBRARIAN"->List.of("READER","ADMIN");case "READER"->List.of("ADMIN","LIBRARIAN");default->throw new ResponseStatusException(HttpStatus.FORBIDDEN,"Chat not allowed");};}
  private void peer(Map<String,Object> me,long pid){
    long uid=id(me.get("id"));var r=roles(me.get("role"));
    need(uid!=pid&&count("SELECT COUNT(*) FROM app_users WHERE id=? AND role IN (?,?) AND active=TRUE AND deleted_at IS NULL AND (banned_until IS NULL OR banned_until<CURRENT_TIMESTAMP)",pid,r.get(0),r.get(1))==1,HttpStatus.FORBIDDEN,"Contact not available");
  }
  @GetMapping("/contact/people")
  public List<Map<String,Object>> people(Principal p,@RequestParam(defaultValue="") String search){
    var me=viewer(p);long uid=id(me.get("id"));var r=roles(me.get("role"));
    need(search.length()<=120,HttpStatus.BAD_REQUEST,"Search too long");String like="%"+search.toLowerCase(Locale.ROOT).trim()+"%";
    return db.queryForList("""
      SELECT u.id,u.full_name,u.role,
        (SELECT COUNT(*) FROM portal_messages m WHERE m.sender_id=u.id AND m.recipient_id=? AND m.read_at IS NULL) AS unread,
        (SELECT MAX(m.id) FROM portal_messages m WHERE (m.sender_id=u.id AND m.recipient_id=?) OR (m.sender_id=? AND m.recipient_id=u.id)) AS latest
      FROM app_users u WHERE u.id<>? AND u.role IN (?,?) AND u.active=TRUE AND u.deleted_at IS NULL
        AND (u.banned_until IS NULL OR u.banned_until<CURRENT_TIMESTAMP)
        AND LOWER(u.full_name) LIKE ?
      ORDER BY CASE WHEN u.role='ADMIN' THEN 0 WHEN u.role='LIBRARIAN' THEN 1 ELSE 2 END,
        COALESCE((SELECT MAX(m.id) FROM portal_messages m WHERE (m.sender_id=u.id AND m.recipient_id=?) OR (m.sender_id=? AND m.recipient_id=u.id)),0) DESC,u.full_name LIMIT 200
      """,uid,uid,uid,uid,r.get(0),r.get(1),like,uid,uid);
  }
  @GetMapping("/contact/unread")
  public Map<String,Object> unread(Principal p){long uid=id(viewer(p).get("id"));return Map.of("unread",count("SELECT COUNT(*) FROM portal_messages WHERE recipient_id=? AND read_at IS NULL",uid));}
  @GetMapping("/contact/{pid}/messages")
  public List<Map<String,Object>> messages(Principal p,@PathVariable long pid,@RequestParam(defaultValue="9223372036854775807") long before){
    var me=viewer(p);long uid=id(me.get("id"));peer(me,pid);
    var rows=db.queryForList("""
      SELECT id,sender_id,recipient_id,body,created_at,read_at FROM portal_messages
      WHERE ((sender_id=? AND recipient_id=?) OR (sender_id=? AND recipient_id=?)) AND id<? ORDER BY id DESC LIMIT 100
      """,uid,pid,pid,uid,before);
    Collections.reverse(rows);return rows;
  }
  public record Message(String text){}
  @PostMapping("/contact/{pid}/messages") @Transactional
  public Map<String,Object> send(Principal p,@PathVariable long pid,@RequestBody Message x){
    var me=viewer(p);long uid=id(me.get("id"));peer(me,pid);
    String body=x==null||x.text()==null?"":x.text().trim();need(!body.isEmpty()&&body.length()<=2000,HttpStatus.BAD_REQUEST,"Message: 1–2000 characters");
    db.queryForList("SELECT id FROM app_users WHERE id=? FOR UPDATE",uid);
    need(count("SELECT COUNT(*) FROM portal_messages WHERE sender_id=? AND created_at>=?",uid,Timestamp.from(Instant.now().minusSeconds(60)))<30,HttpStatus.TOO_MANY_REQUESTS,"Too many messages; try again later");
    db.update("INSERT INTO portal_messages(sender_id,recipient_id,body) VALUES(?,?,?)",uid,pid,body);
    notice(pid,"ParaQ чатында жаңа хабарлама.","Новое сообщение в чате ParaQ.","New message in ParaQ chat.");return Map.of("ok",true);
  }
  public record ReadThrough(long throughId){}
  @PostMapping("/contact/{pid}/read")
  public Map<String,Object> read(Principal p,@PathVariable long pid,@RequestBody ReadThrough x){
    var me=viewer(p);long uid=id(me.get("id"));peer(me,pid);
    need(x!=null&&x.throughId()>0,HttpStatus.BAD_REQUEST,"Invalid message ID");
    db.update("UPDATE portal_messages SET read_at=CURRENT_TIMESTAMP WHERE sender_id=? AND recipient_id=? AND id<=? AND read_at IS NULL",pid,uid,x.throughId());return Map.of("ok",true);
  }

  @PostMapping("/reader/reservations/{rid}/renew") @Transactional
  public Map<String,Object> renew(Principal p,@PathVariable long rid){
    long uid=id(viewer(p).get("id"));
    var pre=one("SELECT book_id FROM reservations WHERE id=? AND user_id=?",rid,uid);
    long bid=id(pre.get("book_id"));one("SELECT id FROM books WHERE id=? FOR UPDATE",bid);
    var r=one("SELECT status,due_day,renewed FROM reservations WHERE id=? AND user_id=? FOR UPDATE",rid,uid);
    need("ISSUED".equals(r.get("status"))&&!Boolean.TRUE.equals(r.get("renewed"))&&r.get("due_day")!=null,HttpStatus.BAD_REQUEST,"Only one renewal for issued books");
    LocalDate due=((java.sql.Date)r.get("due_day")).toLocalDate();
    need(!due.isBefore(LocalDate.now(ALMATY)),HttpStatus.BAD_REQUEST,"Book is overdue. Contact the librarian.");
    need(count("SELECT COUNT(*) FROM waitlist WHERE book_id=? AND status='WAITING'",bid)==0,HttpStatus.CONFLICT,"Other readers are waiting");
    due=due.plusDays(7);
    db.update("UPDATE reservations SET due_day=?,renewed=TRUE,updated_at=CURRENT_TIMESTAMP WHERE id=?",java.sql.Date.valueOf(due),rid);
    audit(uid,"RENEW_BOOK","RESERVATION",rid,"New due date: "+due);
    return Map.of("dueDay",due.toString());
  }

  @GetMapping("/staff/portal/summary")
  public Map<String,Object> summary(Principal p){staff(p);return Map.of(
    "reserved",count("SELECT COUNT(*) FROM reservations WHERE status IN ('RESERVED','READY')"),
    "issued",count("SELECT COUNT(*) FROM reservations WHERE status='ISSUED'"),
    "overdue",count("SELECT COUNT(*) FROM reservations WHERE status='ISSUED' AND due_day<?",today()),
    "returned",count("SELECT COUNT(*) FROM reservations WHERE status='RETURNED'"));}
  @GetMapping("/staff/portal/reservations")
  public List<Map<String,Object>> reservations(Principal p,@RequestParam(defaultValue="reservations") String view){
    staff(p);String condition=switch(view){case "reservations","issue"->"r.status IN ('RESERVED','READY')";case "return"->"r.status='ISSUED'";case "overdue"->"r.status='ISSUED' AND r.due_day<?";case "history"->"r.status IN ('RETURNED','CANCELLED','EXPIRED','ISSUED')";default->throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Unknown section");};
    String sql="""
      SELECT r.id,r.user_id,r.pickup_day,r.due_day,r.status,r.renewed,r.updated_at,b.title,u.full_name,u.phone,
       (SELECT l.detail FROM audit_log l WHERE l.subject_type='RESERVATION' AND l.subject_id=r.id AND l.action='RETURN_BOOK' ORDER BY l.id DESC LIMIT 1) AS return_condition
      FROM reservations r JOIN books b ON b.id=r.book_id JOIN app_users u ON u.id=r.user_id WHERE
      """+condition+" ORDER BY "+("overdue".equals(view)?"r.due_day ASC,r.id ASC":"r.updated_at DESC,r.id DESC")+" LIMIT 1000";
    return "overdue".equals(view)?db.queryForList(sql,today()):db.queryForList(sql);
  }
  @PostMapping("/staff/portal/reminder/{rid}") @Transactional
  public Map<String,Object> reminder(Principal p,@PathVariable long rid){
    long actor=id(staff(p).get("id"));var r=one("SELECT user_id,status,due_day FROM reservations WHERE id=? FOR UPDATE",rid);
    need("ISSUED".equals(r.get("status"))&&r.get("due_day")!=null&&((java.sql.Date)r.get("due_day")).before(today()),HttpStatus.BAD_REQUEST,"Only overdue books");
    need(count("SELECT COUNT(*) FROM audit_log WHERE action='OVERDUE_REMINDER' AND subject_type='RESERVATION' AND subject_id=? AND created_at>=?",rid,Timestamp.from(Instant.now().minusSeconds(86400)))==0,HttpStatus.CONFLICT,"Reminder already sent in the last 24 hours");
    long uid=id(r.get("user_id"));String suffix=" #"+rid;
    notice(uid,"Кітаптың қайтару мерзімі өтті. Кітапханамен байланысыңыз."+suffix,"Срок возврата книги истёк. Свяжитесь с библиотекой."+suffix,"Your book is overdue. Please contact the library."+suffix);
    audit(actor,"OVERDUE_REMINDER","RESERVATION",rid,"Reminder sent");return Map.of("ok",true);
  }
}
