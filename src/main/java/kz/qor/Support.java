package kz.qor;

import static kz.qor.Api.*;

import jakarta.servlet.http.HttpServletRequest;
import java.time.Clock;
import java.util.*;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api")
class Support {
  final Db db;
  final LoginThrottle guestLimit = new LoginThrottle(Clock.systemUTC());
  final LoginThrottle messageLimit = new LoginThrottle(Clock.systemUTC(), 40, 60000);

  Support(Db db) {
    this.db = db;
  }

  static String role(Authentication a) {
    return a.getAuthorities().iterator().next().getAuthority().substring(5);
  }

  static final String ACCESS = "(c.owner_id=? OR c.target_role=?)";

  @GetMapping("/profile/chats")
  Object list(
      Authentication a,
      @RequestParam(defaultValue = "") String q,
      @RequestParam(defaultValue = "false") boolean archived) {
    return db.app.queryForList(
        """
        SELECT c.id,c.subject,c.target_role,c.closed,c.order_id,u.username,c.created_at,
        (SELECT count(*) FROM messages m WHERE m.conversation_id=c.id AND m.sender_id<>? AND m.id>coalesce(r.last_id,0)) unread
        FROM conversations c JOIN chat_people u ON u.id=c.owner_id LEFT JOIN thread_reads r ON r.conversation_id=c.id AND r.user_id=?
        WHERE\
        """
            + " "
            + ACCESS
            + " AND c.closed=? AND (c.subject ILIKE ? OR EXISTS(SELECT FROM messages m WHERE"
            + " m.conversation_id=c.id AND m.body ILIKE ?)) ORDER BY c.id DESC LIMIT 100",
        principal(a).id,
        principal(a).id,
        principal(a).id,
        role(a),
        archived,
        "%" + q + "%",
        "%" + q + "%");
  }

  void limit(Authentication a) {
    if (!messageLimit.allow("chat" + principal(a).id))
      throw new org.springframework.web.server.ResponseStatusException(
          org.springframework.http.HttpStatus.TOO_MANY_REQUESTS);
  }

  @PostMapping("/profile/chats")
  Object start(Authentication a, @RequestBody Map<String, Object> b) {
    limit(a);
    String target = text(b, "target", 20, true),
        subject = text(b, "subject", 160, true),
        body = text(b, "body", 2000, true);
    long uid = principal(a).id;
    if (!Set.of("MANAGER", "WAREHOUSE").contains(target) || target.equals(role(a)))
      throw bad("invalid");
    Long order =
        b.get("order_id") == null || b.get("order_id").toString().isBlank()
            ? null
            : num(b, "order_id", 1, Long.MAX_VALUE);
    return db.write(
        db.app,
        actor(a),
        "Conversation",
        () -> {
          if (order != null)
            one(
                role(a).equals("CUSTOMER")
                    ? db.app
                    : role(a).equals("MANAGER") ? db.manager : db.warehouse,
                "SELECT o.id FROM orders o JOIN customers c ON c.id=o.customer_id WHERE o.id=? AND"
                    + " (c.user_id=? OR ?)",
                order,
                uid,
                !role(a).equals("CUSTOMER"));
          var c =
              one(
                  db.app,
                  "INSERT INTO conversations(owner_id,target_role,order_id,subject) VALUES(?,?,?,?)"
                      + " RETURNING id",
                  uid,
                  target,
                  order,
                  subject);
          send((long) c.get("id"), uid, body);
          return c;
        });
  }

  private void send(long id, long uid, String body) {
    db.app.update(
        "INSERT INTO messages(conversation_id,sender_id,body) VALUES(?,?,?)", id, uid, body);
  }

  @PostMapping("/profile/chats/{id}/messages")
  Object post(Authentication a, @PathVariable long id, @RequestBody Map<String, Object> b) {
    limit(a);
    return db.write(
        db.app,
        actor(a),
        "Message",
        () -> {
          one(
              db.app,
              "SELECT c.id FROM conversations c WHERE c.id=? AND NOT c.closed AND "
                  + ACCESS
                  + " FOR UPDATE",
              id,
              principal(a).id,
              role(a));
          send(id, principal(a).id, text(b, "body", 2000, true));
          return ok();
        });
  }

  @GetMapping("/profile/chats/{id}/messages")
  Object read(
      Authentication a, @PathVariable long id, @RequestParam(defaultValue = "0") long after) {
    one(
        db.app,
        "SELECT c.id FROM conversations c WHERE c.id=? AND " + ACCESS,
        id,
        principal(a).id,
        role(a));
    return db.app.queryForList(
        "SELECT m.id,m.body,m.created_at,u.username FROM messages m JOIN chat_people u ON"
            + " u.id=m.sender_id WHERE m.conversation_id=? AND m.id>? ORDER BY m.id LIMIT 100",
        id,
        after);
  }

  @PostMapping("/profile/chats/{id}/read")
  Object mark(Authentication a, @PathVariable long id, @RequestBody Map<String, Object> b) {
    db.app.update(
        """
        INSERT INTO thread_reads(user_id,conversation_id,last_id)
        SELECT ?,c.id,m.id FROM conversations c JOIN messages m ON m.conversation_id=c.id
        WHERE c.id=? AND m.id=? AND\
        """
            + " "
            + ACCESS
            + " ON CONFLICT(user_id,conversation_id) DO UPDATE SET"
            + " last_id=greatest(thread_reads.last_id,excluded.last_id)",
        principal(a).id,
        id,
        num(b, "last", 1, Long.MAX_VALUE),
        principal(a).id,
        role(a));
    return ok();
  }

  @PostMapping("/profile/chats/{id}/close")
  Object close(Authentication a, @PathVariable long id) {
    if (db.app.update(
            "UPDATE conversations c SET closed=true WHERE c.id=? AND " + ACCESS,
            id,
            principal(a).id,
            role(a))
        == 0) throw missing();
    return ok();
  }

  @PostMapping("/support")
  Object guest(@RequestBody Map<String, Object> b, HttpServletRequest req) {
    if (!guestLimit.allow(req.getRemoteAddr()))
      throw new org.springframework.web.server.ResponseStatusException(
          org.springframework.http.HttpStatus.TOO_MANY_REQUESTS);
    UUID id = UUID.randomUUID();
    db.app.update(
        "INSERT INTO guest_tickets(id,subject,body) VALUES(?,?,?)",
        id,
        text(b, "subject", 160, true),
        text(b, "body", 2000, true));
    return Map.of("id", id);
  }

  @PostMapping("/support/status")
  Object guestStatus(@RequestBody Map<String, Object> b) {
    return one(
        db.app, "SELECT * FROM public.ticket_reply(?)", UUID.fromString(text(b, "id", 36, true)));
  }

  @GetMapping("/manager/support")
  Object guests() {
    return db.manager.queryForList(
        "SELECT id,subject,body,reply,created_at FROM guest_tickets ORDER BY created_at DESC LIMIT"
            + " 80");
  }

  @PostMapping("/manager/support/{id}")
  Object guestReply(@PathVariable UUID id, @RequestBody Map<String, Object> b) {
    db.manager.update(
        "UPDATE guest_tickets SET reply=? WHERE id=?", text(b, "body", 2000, true), id);
    return ok();
  }
}
