package kz.qor;

import java.util.*;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.Authentication;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api")
public class Api {
  final Db db;
  final PasswordEncoder encoder;
  final Backups backups;

  public Api(Db db, PasswordEncoder encoder, Backups backups) {
    this.db = db;
    this.encoder = encoder;
    this.backups = backups;
  }

  static ResponseStatusException bad(String s) {
    return new ResponseStatusException(HttpStatus.BAD_REQUEST, s);
  }

  static ResponseStatusException missing() {
    return new ResponseStatusException(HttpStatus.NOT_FOUND, "Not found");
  }

  static String text(Map<String, Object> b, String k, int max, boolean required) {
    Object o = b.get(k);
    String s = o == null ? "" : o.toString().trim();
    if (s.length() > max || (required && s.isEmpty())) throw bad(k + " invalid");
    return s;
  }

  static long num(Map<String, Object> b, String k, long min, long max) {
    try {
      long n = Long.parseLong(String.valueOf(b.get(k)));
      if (n < min || n > max) throw new Exception();
      return n;
    } catch (Exception e) {
      throw bad(k + " invalid");
    }
  }

  static String phone(Map<String, Object> b) {
    String s = text(b, "phone", 32, true).replaceAll("[^0-9]", "");
    if (s.length() != 11) throw bad("phone invalid");
    if (s.startsWith("8")) s = "7" + s.substring(1);
    if (!s.startsWith("7")) throw bad("phone invalid");
    return "+" + s;
  }

  static String password(Map<String, Object> b) {
    Object value = b.get("password");
    if (!(value instanceof String s)
        || s.isBlank()
        || s.codePointCount(0, s.length()) < 6
        || s.getBytes(java.nio.charset.StandardCharsets.UTF_8).length > 72)
      throw bad("passwordInvalid");
    return s;
  }

  static String staffPassword(Map<String, Object> b) {
    String p = password(b);
    if (p.length() < 12) throw bad("staffPassword");
    return p;
  }

  static String currentPassword(Map<String, Object> b) {
    Object value = b.get("old");
    if (!(value instanceof String s)
        || s.isBlank()
        || s.getBytes(java.nio.charset.StandardCharsets.UTF_8).length > 72)
      throw bad("currentPasswordInvalid");
    return s;
  }

  static String registrationPassword(Map<String, Object> b) {
    String s = password(b);
    if (!s.equals(b.get("password_confirm"))) throw bad("passwordMismatch");
    return s;
  }

  static String username(Map<String, Object> b) {
    Object value = b.get("username");
    if (!(value instanceof String raw)) throw bad("usernameInvalid");
    String s = raw.trim().toLowerCase(Locale.ROOT);
    if (!s.matches("[a-z0-9_.-]{3,80}")) throw bad("usernameInvalid");
    return s;
  }

  static Security.Principal principal(Authentication a) {
    return a != null && a.getPrincipal() instanceof Security.Principal p ? p : null;
  }

  static String actor(Authentication a) {
    var p = principal(a);
    return p == null ? "guest" : p.getUsername();
  }

  static Map<String, Object> one(JdbcTemplate j, String sql, Object... args) {
    var r = j.queryForList(sql, args);
    if (r.isEmpty()) throw missing();
    return r.getFirst();
  }

  static final String PRODUCT =
      "SELECT id,sku,name,brand,price,stock,reserved,damaged,stock-reserved AS"
          + " available,ram,description,warranty,box_contents,low_threshold,storage,color,display,chip,camera,os,image,source_url,active,created_at"
          + " FROM products";
  static final String ORDER =
      "SELECT"
          + " o.id,o.code,o.status,o.total,o.created_at,o.updated_at,o.fulfillment,o.payment,o.comment,(SELECT"
          + " status FROM return_requests WHERE order_id=o.id)"
          + " return_status,c.full_name,c.phone,c.address FROM orders o JOIN customers c ON"
          + " c.id=o.customer_id";

  static Map<String, Object> ok() {
    return Map.of("ok", true);
  }

  @ExceptionHandler(ResponseStatusException.class)
  ResponseEntity<?> response(ResponseStatusException e) {
    return ResponseEntity.status(e.getStatusCode())
        .body(Map.of("error", e.getReason() == null ? "Request failed" : e.getReason()));
  }

  @ExceptionHandler(DataAccessException.class)
  ResponseEntity<?> dbError(DataAccessException e, Authentication a) {
    if (e instanceof org.springframework.jdbc.CannotGetJdbcConnectionException)
      return ResponseEntity.status(503).body(Map.of("error", "unavailable"));
    Throwable cause = e.getMostSpecificCause();
    if (cause instanceof java.sql.SQLException s && "42501".equals(s.getSQLState())) {
      db.event(actor(a), "DENIED", "PostgreSQL 42501");
      return ResponseEntity.status(403)
          .body(Map.of("error", "PostgreSQL: permission denied (42501)"));
    }
    return ResponseEntity.status(409)
        .body(Map.of("error", "Operation rejected: check data, inventory and status"));
  }

  @GetMapping("/ready")
  Map<String, Object> ready() {
    long count =
        db.manager.queryForObject(
            "SELECT count(DISTINCT role) FROM users WHERE role IN ('MANAGER','WAREHOUSE')",
            Long.class);
    if (count != 2
        || !Boolean.TRUE.equals(
            db.manager.queryForObject(
                "SELECT EXISTS(SELECT FROM qor_migrations WHERE version=5)", Boolean.class)))
      throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Starting");
    return Map.of("ready", true, "app", "QOR Mobile");
  }

  @GetMapping("/session")
  Map<String, Object> session(Authentication a, CsrfToken csrf) {
    Map<String, Object> m = new LinkedHashMap<>();
    m.put("csrf", csrf.getToken());
    m.put("header", csrf.getHeaderName());
    var p = principal(a);
    m.put(
        "user",
        p == null
            ? null
            : one(
                db.app,
                "SELECT"
                    + " id,username,full_name,phone,address,role,last_login,created_at,language,theme"
                    + " FROM users WHERE id=?",
                p.id));
    return m;
  }

  @PostMapping("/register")
  Map<String, Object> register(@RequestBody Map<String, Object> b) {
    String login = username(b),
        pass = registrationPassword(b),
        name = text(b, "full_name", 150, true),
        ph = phone(b),
        address = text(b, "address", 300, false);
    if (Set.of("manager", "warehouse").contains(login))
      throw new ResponseStatusException(HttpStatus.CONFLICT, "usernameTaken");
    return db.write(
        db.app,
        login,
        "Registration",
        () -> {
          try {
            db.app.update(
                "INSERT INTO users(username,password_hash,full_name,phone,address)"
                    + " VALUES(?,?,?,?,?)",
                login,
                encoder.encode(pass),
                name,
                ph,
                address);
          } catch (DuplicateKeyException e) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "usernameTaken");
          }
          db.event(login, "REGISTER", "OK");
          return ok();
        });
  }

  JdbcTemplate profileDb(Authentication a) {
    return a.getAuthorities().stream().anyMatch(x -> x.getAuthority().equals("ROLE_CUSTOMER"))
        ? db.app
        : db.manager;
  }

  @PutMapping("/profile/details")
  Map<String, Object> profile(Authentication a, @RequestBody Map<String, Object> b) {
    var p = principal(a);
    var hash =
        profileDb(a)
            .queryForObject("SELECT password_hash FROM users WHERE id=?", String.class, p.id);
    if (!encoder.matches(currentPassword(b), hash)) throw bad("wrongCurrentPassword");
    profileDb(a)
        .update(
            "UPDATE users SET full_name=?,phone=?,address=? WHERE id=?",
            text(b, "full_name", 150, true),
            phone(b),
            text(b, "address", 300, false),
            p.id);
    return ok();
  }

  @PostMapping("/profile/username")
  Map<String, Object> changeUsername(Authentication a, @RequestBody Map<String, Object> b) {
    var p = principal(a);
    String login = username(b), old = currentPassword(b);
    return db.write(
        profileDb(a),
        actor(a),
        "Username change",
        () -> {
          var u =
              one(
                  profileDb(a),
                  "SELECT password_hash,active,auth_version FROM users WHERE id=? FOR UPDATE",
                  p.id);
          if (!Boolean.TRUE.equals(u.get("active"))
              || ((Number) u.get("auth_version")).intValue() != p.version)
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED);
          if (!encoder.matches(old, u.get("password_hash").toString()))
            throw bad("wrongCurrentPassword");
          if (Set.of("manager", "warehouse").contains(login) && !login.equals(p.getUsername()))
            throw new ResponseStatusException(HttpStatus.CONFLICT, "usernameTaken");
          try {
            profileDb(a)
                .update(
                    "UPDATE users SET username=?,auth_version=auth_version+1 WHERE id=?",
                    login,
                    p.id);
          } catch (DuplicateKeyException e) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "usernameTaken");
          }
          profileDb(a)
              .update(
                  "INSERT INTO security_log(actor,action,detail) VALUES(?,?,?)",
                  actor(a),
                  "USERNAME_CHANGED",
                  login);
          return ok();
        });
  }

  @PostMapping("/profile/password")
  Map<String, Object> changePassword(Authentication a, @RequestBody Map<String, Object> b) {
    var p = principal(a);
    String next = registrationPassword(b), old = currentPassword(b);
    if (profileDb(a) == db.manager) staffPassword(b);
    return db.write(
        profileDb(a),
        actor(a),
        "Password change",
        () -> {
          var u =
              one(
                  profileDb(a),
                  "SELECT password_hash,active,auth_version FROM users WHERE id=? FOR UPDATE",
                  p.id);
          if (!Boolean.TRUE.equals(u.get("active"))
              || ((Number) u.get("auth_version")).intValue() != p.version)
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED);
          if (!encoder.matches(old, u.get("password_hash").toString()))
            throw bad("wrongCurrentPassword");
          profileDb(a)
              .update(
                  "UPDATE users SET password_hash=?,auth_version=auth_version+1 WHERE id=?",
                  encoder.encode(next),
                  p.id);
          profileDb(a)
              .update(
                  "INSERT INTO security_log(actor,action,detail) VALUES(?,?,?)",
                  actor(a),
                  "PASSWORD",
                  "Changed");
          return ok();
        });
  }

  @PostMapping("/profile/sessions")
  Map<String, Object> sessions(Authentication a) {
    profileDb(a).update("UPDATE users SET auth_version=auth_version+1 WHERE id=?", principal(a).id);
    profileDb(a)
        .update(
            "INSERT INTO security_log(actor,action,detail) VALUES(?,?,?)",
            actor(a),
            "SESSIONS",
            "Revoked all sessions");
    return ok();
  }

  @GetMapping("/products")
  List<Map<String, Object>> products() {
    return db.app.queryForList(
        "SELECT p.id,p.sku,p.name,p.brand,p.price,p.stock-p.reserved AS"
            + " available,p.ram,p.description,p.low_threshold,p.storage,p.color,p.display,p.chip,p.camera,p.os,p.image,p.source_url,p.created_at,coalesce(s.sold,0)"
            + " sold FROM products p LEFT JOIN public.product_sales s ON s.product_id=p.id WHERE"
            + " p.active ORDER BY p.id");
  }

  @PostMapping("/orders")
  Map<String, Object> order(
      Authentication auth,
      jakarta.servlet.http.HttpSession session,
      @RequestBody CheckoutRequest request) {
    var p = principal(auth);
    if (p != null
        && !p.getAuthorities().stream().anyMatch(x -> x.getAuthority().equals("ROLE_CUSTOMER")))
      throw bad("customerOnly");
    var data = request.validated();
    String scope;
    if (p != null) scope = "user:" + p.id;
    else {
      synchronized (session) {
        if (session.getAttribute("qor.cart") == null)
          session.setAttribute("qor.cart", UUID.randomUUID().toString());
        scope = "guest:" + session.getAttribute("qor.cart");
      }
    }
    return db.write(
        db.app,
        actor(auth),
        "Checkout",
        () ->
            one(
                db.app,
                "SELECT * FROM public.checkout(?,?,?,?::jsonb,?::jsonb)",
                scope,
                request.request_id(),
                p == null ? null : p.id,
                Json.encode(data),
                Json.encode(request.normalizedItems())));
  }

  List<Map<String, Object>> withItems(JdbcTemplate j, List<Map<String, Object>> rows) {
    if (rows.isEmpty()) return rows;
    var byId = new HashMap<Long, Map<String, Object>>();
    for (var row : rows) {
      row.put("items", new ArrayList<>());
      row.put("history", new ArrayList<>());
      byId.put(((Number) row.get("id")).longValue(), row);
    }
    var named = new org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate(j);
    for (String field : List.of("items", "history")) {
      String query =
          field.equals("items")
              ? "SELECT order_id,product_id,product_name,quantity,unit_price FROM order_items"
              : "SELECT order_id,status,created_at FROM order_history";
      for (var item :
          named.queryForList(
              query + " WHERE order_id IN (:ids) ORDER BY id", Map.of("ids", byId.keySet()))) {
        ((List<Object>) byId.get(((Number) item.get("order_id")).longValue()).get(field)).add(item);
      }
    }
    return rows;
  }

  @PostMapping("/track")
  Map<String, Object> track(@RequestBody Map<String, Object> b) {
    String code = text(b, "code", 40, true).toUpperCase(Locale.ROOT);
    String ph = phone(b);
    String result =
        db.app.queryForObject("SELECT public.track_order(?,?)::text", String.class, code, ph);
    if (result == null) throw missing();
    try {
      return Json.MAPPER.readValue(
          result, new com.fasterxml.jackson.core.type.TypeReference<Map<String, Object>>() {});
    } catch (java.io.IOException e) {
      throw new IllegalStateException(e);
    }
  }

  @GetMapping("/profile/orders")
  List<Map<String, Object>> myOrders(Authentication a) {
    return withItems(
        db.app,
        db.app.queryForList(
            ORDER + " WHERE c.user_id=? ORDER BY o.id DESC LIMIT 200", principal(a).id));
  }

  @GetMapping("/manager/products")
  List<Map<String, Object>> managerProducts() {
    return db.manager.queryForList(PRODUCT + " ORDER BY id");
  }

  @GetMapping("/warehouse/products")
  List<Map<String, Object>> warehouseProducts() {
    return db.warehouse.queryForList(Reports.INVENTORY + " ORDER BY p.id");
  }

  private Object[] productFields(Map<String, Object> b) {
    String image = text(b, "image", 1000, false), source = text(b, "source_url", 1000, false);
    if (!image.isEmpty()
        && !image.equals("/img/iphone16promax.webp")
        && !image.startsWith("https://")
        && !image.matches("/img/phone-[0-9]{2}\\.svg")) throw bad("Image must be HTTPS URL");
    if (!source.isEmpty() && !source.startsWith("https://")) throw bad("Source must be HTTPS URL");
    return new Object[] {
      text(b, "name", 150, true),
      text(b, "brand", 60, true),
      num(b, "price", 1, 100000000),
      text(b, "storage", 40, true),
      text(b, "color", 70, true),
      text(b, "display", 100, true),
      text(b, "chip", 100, true),
      text(b, "camera", 100, true),
      text(b, "os", 60, true),
      image,
      source,
      text(b, "ram", 40, false),
      text(b, "description", 4000, false),
      b.containsKey("low_threshold") ? num(b, "low_threshold", 0, 1000000) : 5,
      text(b, "warranty", 240, false),
      text(b, "box_contents", 300, false)
    };
  }

  @PostMapping("/manager/products")
  Map<String, Object> addProduct(Authentication a, @RequestBody Map<String, Object> b) {
    Object[] v = productFields(b);
    List<Object> args = new ArrayList<>(Arrays.asList(v));
    args.addFirst("QOR-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase(Locale.ROOT));
    return db.write(
        db.manager,
        actor(a),
        "New product",
        () -> {
          db.manager.update(
              "INSERT INTO"
                  + " products(sku,name,brand,price,storage,color,display,chip,camera,os,image,source_url,ram,description,low_threshold,warranty,box_contents)"
                  + " VALUES(?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)",
              args.toArray());
          return ok();
        });
  }

  @PutMapping("/manager/products/{id}")
  Map<String, Object> editProduct(
      Authentication a, @PathVariable long id, @RequestBody Map<String, Object> b) {
    Object[] v = productFields(b);
    String reason = text(b, "reason", 300, false);
    return db.write(
        db.manager,
        actor(a),
        reason,
        () -> {
          long old =
              db.manager.queryForObject(
                  "SELECT price FROM products WHERE id=? FOR UPDATE", Long.class, id);
          long next = (long) v[2];
          if (old != next && reason.isEmpty()) throw bad("Price change reason required");
          if (Math.abs(next - old) * 100 > old * 30 && !Boolean.TRUE.equals(b.get("confirm")))
            throw bad("Price change over 30%; confirmation required");
          var args = new ArrayList<>(Arrays.asList(v));
          args.add(id);
          db.manager.update(
              "UPDATE products SET"
                  + " name=?,brand=?,price=?,storage=?,color=?,display=?,chip=?,camera=?,os=?,image=?,source_url=?,ram=?,description=?,low_threshold=?,warranty=?,box_contents=?"
                  + " WHERE id=?",
              args.toArray());
          return ok();
        });
  }

  @PostMapping("/manager/products/{id}/archive")
  Map<String, Object> archive(
      Authentication a, @PathVariable long id, @RequestBody Map<String, Object> b) {
    return db.write(
        db.manager,
        actor(a),
        "Archive status",
        () -> {
          db.manager.update(
              "UPDATE products SET active=? WHERE id=?", Boolean.TRUE.equals(b.get("active")), id);
          return ok();
        });
  }

  @PostMapping("/warehouse/products/{id}/stock")
  Map<String, Object> stock(
      Authentication a, @PathVariable long id, @RequestBody Map<String, Object> b) {
    String op = text(b, "op", 30, true), reason = text(b, "reason", 300, true);
    var key = UUID.fromString(text(b, "request_id", 36, true));
    int n = (int) num(b, "quantity", 0, 1000000);
    return db.write(
        db.warehouse,
        actor(a),
        reason,
        () -> {
          db.warehouse.query("SELECT public.stock_move(?,?,?,?)", rs -> {}, id, op, n, key);
          return ok();
        });
  }

  @GetMapping("/manager/orders")
  List<Map<String, Object>> managerOrders() {
    return withItems(db.manager, db.manager.queryForList(ORDER + " ORDER BY o.id DESC LIMIT 200"));
  }

  @GetMapping("/warehouse/orders")
  List<Map<String, Object>> warehouseOrders() {
    return withItems(
        db.warehouse, db.warehouse.queryForList(ORDER + " ORDER BY o.id DESC LIMIT 200"));
  }

  @PostMapping("/warehouse/orders/{id}/status")
  Map<String, Object> status(
      Authentication a, @PathVariable long id, @RequestBody Map<String, Object> b) {
    return db.write(
        db.warehouse,
        actor(a),
        "Order workflow",
        () -> {
          db.warehouse.query(
              "SELECT advance_order(?,?,?)",
              rs -> {},
              id,
              text(b, "status", 24, true),
              Boolean.TRUE.equals(b.get("damaged")));
          return ok();
        });
  }

  @GetMapping("/manager/users")
  List<Map<String, Object>> customersList() {
    return db.manager.queryForList(
        "SELECT id,username,full_name,phone,active,created_at,last_login,account_reason,deleted_at"
            + " FROM users WHERE role='CUSTOMER' ORDER BY id DESC");
  }

  @GetMapping("/manager/users/{id}/orders")
  List<Map<String, Object>> customerOrders(@PathVariable long id) {
    one(db.manager, "SELECT id FROM users WHERE id=? AND role='CUSTOMER'", id);
    return withItems(
        db.manager,
        db.manager.queryForList(ORDER + " WHERE c.user_id=? ORDER BY o.id DESC LIMIT 200", id));
  }

  @PostMapping("/manager/users/{id}/state")
  Map<String, Object> customerState(
      Authentication a, @PathVariable long id, @RequestBody Map<String, Object> b) {
    String operation = text(b, "operation", 20, true), reason = text(b, "reason", 300, true);
    if (!Set.of("block", "unblock", "delete").contains(operation)) throw bad("Invalid operation");
    if (!Boolean.TRUE.equals(b.get("confirm"))) throw bad("Confirmation required");
    return db.write(
        db.manager,
        actor(a),
        reason,
        () -> {
          var u =
              one(
                  db.manager,
                  "SELECT username,deleted_at FROM users WHERE id=? AND role='CUSTOMER' FOR UPDATE",
                  id);
          if (u.get("deleted_at") != null) throw bad("accountDeleted");
          int changed =
              db.manager.update(
                  "UPDATE users SET active=?,account_reason=?,deleted_at=CASE WHEN ? THEN now()"
                      + " ELSE deleted_at END,auth_version=auth_version+1 WHERE id=? AND"
                      + " role='CUSTOMER'",
                  operation.equals("unblock"),
                  reason,
                  operation.equals("delete"),
                  id);
          if (changed != 1) throw missing();
          db.manager.update(
              "INSERT INTO security_log(actor,action,detail) VALUES(?,?,?)",
              actor(a),
              "CUSTOMER_" + operation.toUpperCase(Locale.ROOT),
              "#" + id + " " + u.get("username"));
          return ok();
        });
  }

  @PostMapping("/manager/users/{id}/password")
  Map<String, Object> customerPassword(
      Authentication a, @PathVariable long id, @RequestBody Map<String, Object> b) {
    String pass = registrationPassword(b);
    if (!Boolean.TRUE.equals(b.get("confirm"))) throw bad("Confirmation required");
    return db.write(
        db.manager,
        actor(a),
        "Customer password reset",
        () -> {
          if (db.manager.update(
                  "UPDATE users SET password_hash=?,auth_version=auth_version+1 WHERE id=? AND"
                      + " role='CUSTOMER' AND deleted_at IS NULL",
                  encoder.encode(pass),
                  id)
              != 1) throw missing();
          db.manager.update(
              "INSERT INTO security_log(actor,action,detail) VALUES(?,?,?)",
              actor(a),
              "CUSTOMER_RESET",
              "#" + id);
          return ok();
        });
  }

  @GetMapping("/manager/staff")
  Object staff() {
    return db.manager.queryForList(
        "SELECT id,username,full_name,active,last_login,created_at,role,account_reason FROM users"
            + " WHERE role IN ('MANAGER','WAREHOUSE') ORDER BY id LIMIT 300");
  }

  @PostMapping("/manager/staff")
  Object addStaff(Authentication a, @RequestBody Map<String, Object> b) {
    String login = username(b), role = Objects.toString(b.getOrDefault("role", "WAREHOUSE"));
    if (!Set.of("MANAGER", "WAREHOUSE").contains(role)
        || Set.of("manager", "warehouse").contains(login)) throw bad("invalid");
    return db.write(
        db.manager,
        actor(a),
        "Staff account",
        () -> {
          db.manager.update(
              "INSERT INTO users(username,password_hash,full_name,role) VALUES(?,?,?,?)",
              login,
              encoder.encode(staffPassword(b)),
              text(b, "full_name", 150, true),
              role);
          db.manager.update(
              "INSERT INTO security_log(actor,action,detail) VALUES(?,'STAFF_ADD',?)",
              actor(a),
              login + " · " + role);
          return ok();
        });
  }

  @PostMapping("/manager/staff/{id}/active")
  Object block(Authentication a, @PathVariable long id, @RequestBody Map<String, Object> b) {
    String reason = text(b, "reason", 300, true);
    return db.write(
        db.manager,
        actor(a),
        reason,
        () -> {
          if (db.manager.update(
                  "UPDATE users SET active=?,account_reason=?,auth_version=auth_version+1 WHERE"
                      + " id=? AND role IN ('MANAGER','WAREHOUSE')",
                  Boolean.TRUE.equals(b.get("active")),
                  reason,
                  id)
              == 0) throw missing();
          db.manager.update(
              "INSERT INTO security_log(actor,action,detail) VALUES(?,'STAFF_ACTIVE',?)",
              actor(a),
              "#" + id + " · " + reason);
          return ok();
        });
  }

  @PostMapping("/manager/staff/{id}/password")
  Object reset(Authentication a, @PathVariable long id, @RequestBody Map<String, Object> b) {
    return db.write(
        db.manager,
        actor(a),
        "Staff reset",
        () -> {
          if (db.manager.update(
                  "UPDATE users SET password_hash=?,auth_version=auth_version+1 WHERE id=? AND role"
                      + " IN ('MANAGER','WAREHOUSE')",
                  encoder.encode(staffPassword(b)),
                  id)
              == 0) throw missing();
          db.manager.update(
              "INSERT INTO security_log(actor,action,detail) VALUES(?,'STAFF_RESET',?)",
              actor(a),
              "#" + id);
          return ok();
        });
  }

  @GetMapping("/manager/audit")
  List<Map<String, Object>> audit(
      @RequestParam(defaultValue = "") String actor,
      @RequestParam(defaultValue = "") String action,
      @RequestParam(defaultValue = "") String db_user,
      @RequestParam(required = false) java.time.LocalDate from,
      @RequestParam(required = false) java.time.LocalDate to,
      @RequestParam(defaultValue = "200") int size) {
    String sql =
        "SELECT a.*,p.name FROM audit_log a LEFT JOIN products p ON p.id=a.product_id WHERE a.actor"
            + " ILIKE ? AND a.action ILIKE ? AND a.db_user ILIKE ?";
    var params =
        new ArrayList<Object>(List.of("%" + actor + "%", "%" + action + "%", "%" + db_user + "%"));
    if (from != null) {
      sql += " AND a.created_at>=(?::date::timestamp AT TIME ZONE 'Asia/Almaty')";
      params.add(from);
    }
    if (to != null) {
      sql += " AND a.created_at<((?::date+1)::timestamp AT TIME ZONE 'Asia/Almaty')";
      params.add(to);
    }
    params.add(Math.clamp(size, 1, 1000));
    return db.manager.queryForList(sql + " ORDER BY a.id DESC LIMIT ?", params.toArray());
  }

  @GetMapping("/manager/security")
  List<Map<String, Object>> security() {
    return db.manager.queryForList("SELECT * FROM security_log ORDER BY id DESC LIMIT 500");
  }

  @GetMapping("/warehouse/audit")
  List<Map<String, Object>> ownAudit(Authentication a) {
    return db.warehouse.queryForList(
        "SELECT a.*,p.name FROM audit_log a LEFT JOIN products p ON p.id=a.product_id WHERE actor=?"
            + " ORDER BY a.id DESC LIMIT 500",
        actor(a));
  }

  @GetMapping("/manager/backups")
  Object backupList() {
    return backups.list();
  }

  @PostMapping("/manager/backups")
  Object backupCreate(Authentication a) {
    var b = backups.create();
    db.event(actor(a), "BACKUP", b.toString());
    return b;
  }

  @GetMapping("/manager/backups/{name}/download")
  ResponseEntity<org.springframework.core.io.Resource> download(@PathVariable String name) {
    var f = backups.file(name);
    return ResponseEntity.ok()
        .header("Content-Disposition", "attachment; filename=" + name)
        .contentType(MediaType.APPLICATION_OCTET_STREAM)
        .body(new org.springframework.core.io.FileSystemResource(f));
  }
}
