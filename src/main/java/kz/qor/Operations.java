package kz.qor;

import static kz.qor.Api.*;

import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api")
class Operations {
  final Db db;
  final Api api;

  Operations(Db db, Api api) {
    this.db = db;
    this.api = api;
  }

  JdbcTemplate staff(Authentication a) {
    return Support.role(a).equals("MANAGER") ? db.manager : db.warehouse;
  }

  record InventoryFilter(String q, String kind, String sort) {
    String predicate() {
      return " WHERE concat_ws(' ',p.name,p.brand,p.sku) ILIKE ? "
          + switch (Objects.toString(kind, "")) {
            case "damaged" -> " AND p.damaged>0";
            case "low" -> " AND p.active AND p.stock-p.reserved BETWEEN 1 AND p.low_threshold";
            case "absent" -> " AND p.active AND p.stock=p.reserved";
            case "archived" -> " AND NOT p.active";
            default -> "";
          };
    }

    String ordering() {
      return " ORDER BY "
          + switch (Objects.toString(sort, "")) {
            case "byName" -> "p.name,p.id";
            case "available" -> "p.stock-p.reserved,p.id";
            case "byNew" -> "p.created_at DESC,p.id DESC";
            default -> "p.sku";
          };
    }

    String search() {
      return "%" + Objects.toString(q, "") + "%";
    }
  }

  @GetMapping({"/manager/inventory", "/warehouse/inventory"})
  Object inventory(
      Authentication a,
      @RequestParam(defaultValue = "") String q,
      @RequestParam(defaultValue = "all") String kind,
      @RequestParam(defaultValue = "sku") String sort,
      @RequestParam(defaultValue = "1") int page) {
    var f = new InventoryFilter(q, kind, sort);
    var j = staff(a);
    var total =
        j.queryForObject(
            "SELECT count(*) FROM products p" + f.predicate(), Integer.class, f.search());
    int n = Math.clamp(page, 1, Math.max(1, (total + 19) / 20));
    return Map.of(
        "rows",
        j.queryForList(
            Reports.INVENTORY + f.predicate() + f.ordering() + " LIMIT 20 OFFSET ?",
            f.search(),
            (n - 1) * 20),
        "total",
        total,
        "page",
        n);
  }

  @GetMapping({"/manager/order-page", "/warehouse/order-page", "/profile/order-page"})
  Object orders(
      Authentication a,
      @RequestParam(defaultValue = "") String q,
      @RequestParam(defaultValue = "") String status,
      @RequestParam(defaultValue = "1") int page,
      jakarta.servlet.http.HttpServletRequest req) {
    boolean own = req.getRequestURI().endsWith("/profile/order-page");
    var j = own ? db.app : staff(a);
    String where =
        " WHERE o.code ILIKE ? AND (?='' OR o.status=?)" + (own ? " AND c.user_id=?" : "");
    var args = new ArrayList<Object>(List.of("%" + q + "%", status, status));
    if (own) args.add(principal(a).id);
    int count =
        j.queryForObject(
            "SELECT count(*) FROM orders o JOIN customers c ON c.id=o.customer_id" + where,
            Integer.class,
            args.toArray());
    int n = Math.clamp(page, 1, Math.max(1, (count + 19) / 20));
    args.add((n - 1) * 20);
    return Map.of(
        "total",
        count,
        "page",
        n,
        "rows",
        api.withItems(
            j,
            j.queryForList(
                ORDER + where + " ORDER BY o.id DESC LIMIT 20 OFFSET ?", args.toArray())));
  }

  @GetMapping("/manager/brands")
  Object brands() {
    return db.manager.queryForList(
        "SELECT brand,count(*) products FROM products GROUP BY brand ORDER BY brand");
  }

  @PostMapping("/manager/brands")
  Object brand(Authentication a, @RequestBody Map<String, Object> b) {
    String old = text(b, "brand", 60, true),
        name = text(b, "name", 60, true),
        reason = text(b, "reason", 300, true);
    return db.write(
        db.manager,
        actor(a),
        reason,
        () -> {
          if (db.manager.update("UPDATE products SET brand=? WHERE brand=?", name, old) == 0)
            throw missing();
          db.manager.update(
              "INSERT INTO security_log(actor,action,detail) VALUES(?,'BRAND',?)",
              actor(a),
              old + " → " + name);
          return ok();
        });
  }

  @PostMapping("/manager/users/{id}/revoke")
  Object revoke(Authentication a, @PathVariable long id) {
    return db.write(
        db.manager,
        actor(a),
        "Session revocation",
        () -> {
          if (db.manager.update(
                  "UPDATE users SET auth_version=auth_version+1 WHERE id=? AND id<>?",
                  id,
                  principal(a).id)
              == 0) throw bad("invalid");
          db.manager.update(
              "INSERT INTO security_log(actor,action,detail) VALUES(?,'SESSIONS',?)",
              actor(a),
              "#" + id);
          return ok();
        });
  }

  @PostMapping("/manager/orders/{id}/service")
  Object service(Authentication a, @PathVariable long id, @RequestBody Map<String, Object> b) {
    String reason = text(b, "reason", 300, true);
    return db.write(
        db.manager,
        actor(a),
        reason,
        () -> {
          if ("cancel".equals(b.get("op")))
            db.manager.query("SELECT manager_cancel(?,?)", r -> {}, id, reason);
          else if ("return".equals(b.get("op"))) {
            one(db.manager, "SELECT id FROM orders WHERE id=? AND status='COMPLETED'", id);
            db.manager.update(
                "INSERT INTO return_requests(order_id,reason) VALUES(?,?)", id, reason);
          } else throw bad("invalid");
          return ok();
        });
  }

  @PostMapping("/warehouse/orders/{id}/inspect")
  Object inspect(
      Authentication a, @PathVariable long id, @RequestBody Map<String, Integer> damaged) {
    return db.write(
        db.warehouse,
        actor(a),
        "Return inspection",
        () -> {
          db.warehouse.query(
              "SELECT receive_return(?,?::jsonb)", r -> {}, id, Json.encode(damaged));
          return ok();
        });
  }

  @GetMapping("/warehouse/overview")
  Object warehouseOverview() {
    var metrics =
        one(
            db.warehouse,
            """
             SELECT count(*) FILTER(WHERE active) products,coalesce(sum(stock-reserved),0) available,coalesce(sum(reserved),0) reserved,coalesce(sum(damaged),0) damaged,
              (SELECT count(*) FROM orders WHERE status='NEW') AS incoming FROM products
            """);
    return Map.of(
        "metrics",
        metrics,
        "low",
        db.warehouse.queryForList(
            "SELECT sku,name,stock-reserved available FROM products WHERE active AND"
                + " stock-reserved<=low_threshold ORDER BY available,id LIMIT 12"));
  }

  @GetMapping("/profile/unread")
  Object unread(Authentication a) {
    long uid = principal(a).id;
    return one(
        db.app,
        """
        SELECT count(*) unread FROM conversations c JOIN messages m ON m.conversation_id=c.id LEFT JOIN thread_reads r ON r.conversation_id=c.id AND r.user_id=?
        WHERE NOT c.closed AND m.sender_id<>? AND m.id>coalesce(r.last_id,0)
        """,
        uid,
        uid);
  }
}
