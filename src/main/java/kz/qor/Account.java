package kz.qor;

import static kz.qor.Api.*;

import jakarta.servlet.http.HttpSession;
import java.util.*;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api")
class Account {
  final Db db;

  Account(Db db) {
    this.db = db;
  }

  @GetMapping("/profile/sessions")
  Object sessions(Authentication a, HttpSession s) {
    return db.app.queryForList(
        "SELECT started_at,last_seen,id=? AS current FROM user_sessions WHERE user_id=? AND"
            + " version=? AND NOT revoked AND last_seen>now()-interval '30 minutes' ORDER BY"
            + " last_seen DESC LIMIT 80",
        s.getAttribute("qor.sid"),
        principal(a).id,
        principal(a).version);
  }

  @DeleteMapping("/profile/sessions/others")
  Object revoke(Authentication a, HttpSession s) {
    return db.write(
        db.app,
        actor(a),
        "Sign out other devices",
        () -> {
          db.app.update(
              "UPDATE user_sessions SET revoked=true WHERE user_id=? AND id<>?",
              principal(a).id,
              s.getAttribute("qor.sid"));
          db.event(actor(a), "SESSIONS", "OTHER");
          return ok();
        });
  }

  @GetMapping("/profile/addresses")
  Object addresses(Authentication a) {
    return db.app.queryForList(
        "SELECT id,label,address FROM customer_addresses WHERE user_id=? ORDER BY id DESC LIMIT 80",
        principal(a).id);
  }

  @PostMapping("/profile/addresses")
  Object saveAddress(Authentication a, @RequestBody Map<String, Object> b) {
    db.app.update(
        "INSERT INTO customer_addresses(user_id,label,address) VALUES(?,?,?)",
        principal(a).id,
        text(b, "label", 60, true),
        text(b, "address", 300, true));
    return ok();
  }

  @DeleteMapping("/profile/addresses/{id}")
  Object removeAddress(Authentication a, @PathVariable long id) {
    db.app.update("DELETE FROM customer_addresses WHERE user_id=? AND id=?", principal(a).id, id);
    return ok();
  }

  @PutMapping("/profile/preferences")
  Object prefs(Authentication a, @RequestBody Map<String, Object> b) {
    db.app.update(
        "UPDATE users SET language=?,theme=? WHERE id=?",
        text(b, "language", 3, true),
        text(b, "theme", 10, true),
        principal(a).id);
    return ok();
  }

  @GetMapping("/profile/state")
  Object state(Authentication a) {
    return db
        .app
        .queryForList(
            "SELECT cart::text cart,to_json(favorites)::text favorites,to_json(recent)::text recent"
                + " FROM customer_state WHERE user_id=?",
            principal(a).id)
        .stream()
        .findFirst()
        .orElse(Map.of("cart", "{}", "favorites", "[]", "recent", "[]"));
  }

  record CartState(
      Map<Long, Integer> cart, List<Long> favorites, List<Long> recent, UUID merge_id) {}

  @PutMapping("/profile/state")
  Object save(Authentication a, @RequestBody CartState state) {
    if (state.cart == null
        || state.favorites == null
        || state.recent == null
        || state.cart.size() > 100
        || state.favorites.size() > 200
        || state.recent.size() > 20
        || state.cart.entrySet().stream()
            .anyMatch(
                e ->
                    e.getKey() < 1
                        || e.getValue() == null
                        || e.getValue() < 1
                        || e.getValue() > 1000000)) throw bad("invalidCart");
    long uid = principal(a).id;
    return db.write(
        db.app,
        actor(a),
        "Shopping list",
        () -> {
          db.app.update(
              "INSERT INTO customer_state(user_id) VALUES(?) ON CONFLICT DO NOTHING", uid);
          if (state.merge_id != null
              && db.app.update(
                      "INSERT INTO guest_merges VALUES(?,?) ON CONFLICT DO NOTHING",
                      uid,
                      state.merge_id)
                  == 0) return state(a);
          String cart = Json.encode(state.cart),
              fav = Json.encode(state.favorites),
              recent = Json.encode(state.recent);
          if (state.merge_id == null)
            db.app.update(
                "UPDATE customer_state SET cart=?::jsonb,favorites=ARRAY(SELECT"
                    + " jsonb_array_elements_text(?::jsonb)::bigint),recent=ARRAY(SELECT"
                    + " jsonb_array_elements_text(?::jsonb)::bigint) WHERE user_id=?",
                cart,
                fav,
                recent,
                uid);
          else
            db.app.update(
                """
                UPDATE customer_state SET cart=coalesce((SELECT jsonb_object_agg(k,least(n,1000000)) FROM
                 (SELECT key k,sum(value::int) n FROM (SELECT * FROM jsonb_each_text(cart) UNION ALL SELECT * FROM jsonb_each_text(?::jsonb)) z GROUP BY key) q),'{}'),
                 favorites=ARRAY(SELECT DISTINCT x FROM unnest(favorites||ARRAY(SELECT jsonb_array_elements_text(?::jsonb)::bigint)) x LIMIT 200),
                 recent=ARRAY(SELECT x FROM unnest(ARRAY(SELECT jsonb_array_elements_text(?::jsonb)::bigint)||recent) WITH ORDINALITY u(x,n) GROUP BY x ORDER BY min(n) LIMIT 20)
                 WHERE user_id=?
                """,
                cart,
                fav,
                recent,
                uid);
          return state(a);
        });
  }

  @GetMapping("/profile/notifications")
  Object notices(Authentication a) {
    return db.app.queryForList(
        "SELECT id,kind,reference,created_at,read_at FROM notifications WHERE user_id=? ORDER BY id"
            + " DESC LIMIT 100",
        principal(a).id);
  }

  @PostMapping("/profile/notifications/read")
  Object read(Authentication a) {
    db.app.update(
        "UPDATE notifications SET read_at=now() WHERE user_id=? AND read_at IS NULL",
        principal(a).id);
    return ok();
  }

  @DeleteMapping("/profile/notifications/{id}")
  Object delete(Authentication a, @PathVariable long id) {
    db.app.update("DELETE FROM notifications WHERE id=? AND user_id=?", id, principal(a).id);
    return ok();
  }

  @PostMapping("/profile/orders/{id}/action")
  Object handleOrder(Authentication a, @PathVariable long id, @RequestBody Map<String, Object> b) {
    return db.write(
        db.app,
        actor(a),
        "Customer request",
        () -> {
          db.app.query(
              "SELECT customer_order_action(?,?,?,?)",
              r -> {},
              id,
              principal(a).id,
              text(b, "op", 12, true),
              text(b, "reason", 300, false));
          return ok();
        });
  }

  @GetMapping("/manager/returns")
  Object returns() {
    return db.manager.queryForList(
        "SELECT r.*,o.code FROM return_requests r JOIN orders o ON o.id=r.order_id ORDER BY r.id"
            + " DESC LIMIT 150");
  }

  @PostMapping("/manager/returns/{id}")
  Object review(Authentication a, @PathVariable long id, @RequestBody Map<String, Object> b) {
    return db.write(
        db.manager,
        actor(a),
        "Return review",
        () -> {
          String status = Boolean.TRUE.equals(b.get("approve")) ? "APPROVED" : "REJECTED";
          var r =
              one(
                  db.manager,
                  "UPDATE return_requests SET status=? WHERE id=? AND status='PENDING' RETURNING"
                      + " order_id",
                  status,
                  id);
          db.manager.update(
              "INSERT INTO security_log(actor,action,detail) VALUES(?,'RETURN_REVIEW',?)",
              actor(a),
              r.get("order_id") + " " + status);
          return ok();
        });
  }

  @GetMapping("/manager/orders/{id}/notes")
  Object notes(@PathVariable long id) {
    return db.manager.queryForList(
        "SELECT actor,body,created_at FROM order_notes WHERE order_id=? ORDER BY id", id);
  }

  @PostMapping("/manager/orders/{id}/notes")
  Object note(Authentication a, @PathVariable long id, @RequestBody Map<String, Object> b) {
    db.manager.update(
        "INSERT INTO order_notes(order_id,actor,body) VALUES(?,?,?)",
        id,
        actor(a),
        text(b, "body", 500, true));
    return ok();
  }
}
