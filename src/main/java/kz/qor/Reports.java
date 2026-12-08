package kz.qor;

import static kz.qor.Api.*;

import java.io.*;
import java.time.*;
import java.util.*;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.springframework.http.*;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api")
class Reports {
  static final ZoneId ZONE = ZoneId.of("Asia/Almaty");
  final Db db;

  Reports(Db db) {
    this.db = db;
  }

  static LocalDate today() {
    return LocalDate.now(ZONE);
  }

  static void range(LocalDate from, LocalDate to) {
    if (to.isBefore(from) || to.isAfter(today()) || to.isAfter(from.plusDays(365)))
      throw bad("invalidDates");
  }

  static final String DAY = "(h.created_at AT TIME ZONE 'Asia/Almaty')::date";

  List<Map<String, Object>> sales(LocalDate from, LocalDate to) {
    return db.manager.queryForList(
        """
        SELECT (h.created_at AT TIME ZONE 'Asia/Almaty')::date AS day,o.code,h.status,p.sku,p.brand,i.product_name,i.quantity,i.unit_price,i.quantity*i.unit_price AS amount,h.actor
        FROM order_history h JOIN orders o ON o.id=h.order_id JOIN order_items i ON i.order_id=o.id JOIN products p ON p.id=i.product_id
        WHERE NOT o.example_order AND h.created_at >= (?::date::timestamp AT TIME ZONE 'Asia/Almaty') AND h.created_at < ((?::date+1)::timestamp AT TIME ZONE 'Asia/Almaty')
        ORDER BY h.created_at,o.id,i.id
        """,
        from,
        to);
  }

  Map<String, Object> totals(LocalDate from, LocalDate to) {
    return one(
        db.manager,
        """
        SELECT count(*) FILTER(WHERE h.status='NEW') orders,count(*) FILTER(WHERE h.status='COMPLETED') sales,
         coalesce(sum(o.total) FILTER(WHERE h.status='COMPLETED'),0) revenue,
         coalesce(round(avg(o.total) FILTER(WHERE h.status='COMPLETED')),0) average,
         coalesce(sum(o.total) FILTER(WHERE h.status='RETURNED'),0) refunds,
         count(*) FILTER(WHERE h.status='CANCELLED') cancelled
        FROM order_history h JOIN orders o ON o.id=h.order_id WHERE NOT o.example_order AND\
        """
            + " "
            + DAY
            + " BETWEEN ? AND ?",
        from,
        to);
  }

  @GetMapping("/manager/analytics")
  Object analytics(@RequestParam LocalDate from, @RequestParam LocalDate to) {
    range(from, to);
    long days = java.time.temporal.ChronoUnit.DAYS.between(from, to) + 1;
    var trend =
        db.manager.queryForList(
            "SELECT "
                + DAY
                + " AS day,count(*) FILTER(WHERE h.status='NEW') orders,coalesce(sum(o.total)"
                + " FILTER(WHERE h.status='COMPLETED'),0) revenue FROM order_history h JOIN orders"
                + " o ON o.id=h.order_id WHERE NOT o.example_order AND "
                + DAY
                + " BETWEEN ? AND ? GROUP BY 1 ORDER BY 1",
            from,
            to);
    var best =
        db.manager.queryForList(
            "SELECT p.brand,i.product_name,sum(i.quantity) quantity,sum(i.quantity*i.unit_price)"
                + " revenue FROM order_history h JOIN order_items i ON i.order_id=h.order_id JOIN"
                + " products p ON p.id=i.product_id JOIN orders o ON o.id=h.order_id WHERE NOT"
                + " o.example_order AND h.status='COMPLETED' AND "
                + DAY
                + " BETWEEN ? AND ? GROUP BY 1,2 ORDER BY revenue DESC LIMIT 30",
            from,
            to);
    var brands =
        db.manager.queryForList(
            "SELECT p.brand,sum(i.quantity*i.unit_price) revenue FROM order_history h JOIN"
                + " order_items i ON i.order_id=h.order_id JOIN products p ON p.id=i.product_id"
                + " JOIN orders o ON o.id=h.order_id WHERE NOT o.example_order AND"
                + " h.status='COMPLETED' AND "
                + DAY
                + " BETWEEN ? AND ? GROUP BY 1 ORDER BY revenue DESC",
            from,
            to);
    return Map.of(
        "current",
        totals(from, to),
        "previous",
        totals(from.minusDays(days), from.minusDays(1)),
        "trend",
        trend,
        "models",
        best,
        "brands",
        brands);
  }

  @GetMapping("/manager/overview")
  Object overview() {
    var m = totals(today(), today());
    m.putAll(
        one(
            db.manager,
            """
            SELECT (SELECT count(*) FROM products WHERE active) products,(SELECT coalesce(sum(stock),0) FROM products) physical,
            (SELECT count(*) FROM products WHERE active AND stock>reserved AND stock-reserved<=low_threshold) low,
            (SELECT count(*) FROM products WHERE active AND stock=reserved) absent,
            (SELECT count(*) FROM users WHERE role='CUSTOMER' AND deleted_at IS NULL) users,
            (SELECT count(*) FROM users WHERE role<>'CUSTOMER' AND active) staff,
            (SELECT count(*) FROM password_reset_requests WHERE status='PENDING' AND expires_at>now()) recovery,
            (SELECT coalesce(sum(total),0) FROM orders WHERE status='COMPLETED' AND NOT example_order) completedRevenue
            """));
    return m;
  }

  @GetMapping("/manager/active-sessions")
  Object active() {
    return db.manager.queryForList(
        "SELECT u.username,s.started_at,s.last_seen FROM user_sessions s JOIN users u ON"
            + " u.id=s.user_id AND u.auth_version=s.version WHERE NOT s.revoked AND u.active AND"
            + " s.last_seen>now()-interval '30 minutes' ORDER BY s.last_seen DESC LIMIT 150");
  }

  @GetMapping("/manager/stock-trend")
  Object stockTrend() {
    return db.manager.queryForList(
        """
        WITH days AS (SELECT d::date AS day FROM generate_series(greatest((SELECT (applied_at AT TIME ZONE 'Asia/Almaty')::date FROM qor_migrations WHERE version=3),?::date-29),?::date,interval '1 day') d),
        moves AS (SELECT (created_at AT TIME ZONE 'Asia/Almaty')::date AS day,sum(stock_after-stock_before) delta FROM inventory_movements GROUP BY 1)
        SELECT d.day, (SELECT coalesce(sum(stock),0) FROM products) - coalesce(sum(coalesce(m.delta,0)) OVER (ORDER BY d.day DESC ROWS BETWEEN UNBOUNDED PRECEDING AND 1 PRECEDING),0) AS stock
        FROM days d LEFT JOIN moves m ON m.day=d.day ORDER BY d.day
        """,
        today(),
        today());
  }

  @GetMapping({"/manager/movements", "/warehouse/movements"})
  Object movements(org.springframework.security.core.Authentication a) {
    return (Support.role(a).equals("MANAGER") ? db.manager : db.warehouse)
        .queryForList(
            "SELECT m.*,p.sku FROM inventory_movements m JOIN products p ON p.id=m.product_id ORDER"
                + " BY m.id DESC LIMIT 200");
  }

  @Scheduled(fixedDelay = 300000, initialDelay = 1000)
  void archive() {
    var days =
        db.manager.queryForList(
            """
            SELECT s.d::date FROM generate_series(least((SELECT (applied_at AT TIME ZONE 'Asia/Almaty')::date FROM qor_migrations WHERE version=3),
              (SELECT min((created_at AT TIME ZONE 'Asia/Almaty')::date) FROM order_history)), ?::date,interval '1 day') s(d)
            WHERE NOT EXISTS(SELECT FROM report_archive a WHERE a.day=s.d::date) ORDER BY 1 LIMIT 31
            """,
            LocalDate.class,
            today().minusDays(1));
    for (var day : days)
      db.write(
          db.manager,
          "scheduler",
          "Daily report",
          () -> {
            var rows = sales(day, day);
            rows.forEach(r -> r.put("day", r.get("day").toString()));
            int n =
                db.manager.update(
                    "INSERT INTO report_archive(day,payload) VALUES(?,?::jsonb) ON CONFLICT DO"
                        + " NOTHING",
                    day,
                    Json.encode(Map.of("rows", rows, "summary", totals(day, day))));
            if (n > 0)
              db.manager.update(
                  "INSERT INTO notifications(user_id,kind,reference) SELECT id,'REPORT',? FROM"
                      + " users WHERE role='MANAGER' AND active",
                  day.toString());
            return n;
          });
  }

  @GetMapping("/manager/archive")
  Object list() {
    return db.manager.queryForList(
        "SELECT day,created_at FROM report_archive ORDER BY day DESC LIMIT 365");
  }

  static final String[] SALES = {
    "day",
    "code",
    "status",
    "sku",
    "brand",
    "product_name",
    "quantity",
    "unit_price",
    "amount",
    "actor"
  };
  static final String[] STOCK = {
    "sku",
    "name",
    "brand",
    "stock",
    "reserved",
    "available",
    "damaged",
    "sold",
    "returned",
    "last_changed",
    "actor"
  };
  static final Map<String, String> HEADERS =
      Map.ofEntries(
          Map.entry("day", "Күн|Дата|Date"),
          Map.entry("code", "Тапсырыс|Заказ|Order"),
          Map.entry("status", "Күйі|Статус|Status"),
          Map.entry("sku", "SKU|SKU|SKU"),
          Map.entry("brand", "Бренд|Бренд|Brand"),
          Map.entry("product_name", "Модель|Модель|Model"),
          Map.entry("name", "Атауы|Название|Name"),
          Map.entry("quantity", "Саны|Количество|Quantity"),
          Map.entry("unit_price", "Бағасы|Цена за шт.|Unit price"),
          Map.entry("amount", "Сома|Сумма|Amount"),
          Map.entry("actor", "Қызметкер|Сотрудник|Staff"),
          Map.entry("stock", "Қоймада|Физический остаток|Physical stock"),
          Map.entry("reserved", "Резерв|Резерв|Reserved"),
          Map.entry("available", "Қолжетімді|Доступно|Available"),
          Map.entry("damaged", "Ақаулы|Брак|Damaged"),
          Map.entry("sold", "Сатылды|Выдано|Dispatched"),
          Map.entry("returned", "Қайтарылды|Возвращено|Returned"),
          Map.entry("last_changed", "Өзгертілді|Изменено|Last change"),
          Map.entry("orders", "Тапсырыстар|Заказы|Orders"),
          Map.entry("sales", "Сатылым|Продажи|Sales"),
          Map.entry("revenue", "Түсім|Выручка|Revenue"),
          Map.entry("average", "Орташа чек|Средний чек|Average order"),
          Map.entry("refunds", "Қайтарым сомасы|Сумма возвратов|Refunds"),
          Map.entry("cancelled", "Бас тарту|Отмены|Cancellations"),
          Map.entry("details", "Оқиғалар|События|Events"),
          Map.entry("summary", "Қорытынды|Итоги|Summary"),
          Map.entry("NEW", "Жаңа|Новый|New"),
          Map.entry("PREPARING", "Жинақталуда|В сборке|Preparing"),
          Map.entry("READY", "Дайын|Готов|Ready"),
          Map.entry("SHIPPED", "Жөнелтілді|Отправлен|Shipped"),
          Map.entry("COMPLETED", "Аяқталды|Завершён|Completed"),
          Map.entry("CANCELLED", "Бас тартылды|Отменён|Cancelled"),
          Map.entry("RETURNED", "Қайтарылды|Возвращён|Returned"));

  static String label(String key, String lang) {
    var v = HEADERS.get(key);
    return v == null ? key : v.split("\\|")[lang.equals("kk") ? 0 : lang.equals("en") ? 2 : 1];
  }

  static void sheet(
      XSSFWorkbook w, String title, String[] keys, List<Map<String, Object>> rows, String lang) {
    var sheet = w.createSheet(label(title, lang));
    var header = sheet.createRow(0);
    for (int n = 0; n < keys.length; n++) {
      header.createCell(n).setCellValue(label(keys[n], lang));
      sheet.setColumnWidth(n, 5500);
    }
    int i = 1;
    for (var row : rows) {
      var line = sheet.createRow(i++);
      for (int n = 0; n < keys.length; n++) {
        var cell = line.createCell(n);
        var value = row.get(keys[n]);
        if (value instanceof Number k) cell.setCellValue(k.doubleValue());
        else
          cell.setCellValue(
              keys[n].equals("status")
                  ? label(Objects.toString(value, ""), lang)
                  : Objects.toString(value, ""));
      }
    }
    sheet.createFreezePane(0, 1);
    sheet.setAutoFilter(
        new org.apache.poi.ss.util.CellRangeAddress(0, Math.max(0, i - 1), 0, keys.length - 1));
  }

  static ResponseEntity<byte[]> file(XSSFWorkbook w, String name) throws IOException {
    try (w;
        var bytes = new ByteArrayOutputStream()) {
      w.write(bytes);
      return ResponseEntity.ok()
          .header("Content-Disposition", "attachment; filename=" + name + ".xlsx")
          .contentType(
              MediaType.parseMediaType(
                  "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"))
          .body(bytes.toByteArray());
    }
  }

  @GetMapping("/manager/report")
  Object report(
      @RequestParam(required = false) LocalDate from,
      @RequestParam(required = false) LocalDate to,
      @RequestParam(required = false) LocalDate archived,
      @RequestParam(defaultValue = "kk") String lang)
      throws IOException {
    var w = new XSSFWorkbook();
    if (archived != null) {
      var data =
          Json.MAPPER.readValue(
              (String)
                  one(
                          db.manager,
                          "SELECT payload::text payload FROM report_archive WHERE day=?",
                          archived)
                      .get("payload"),
              new com.fasterxml.jackson.core.type.TypeReference<Map<String, Object>>() {});
      sheet(
          w,
          "summary",
          new String[] {"orders", "sales", "revenue", "average", "refunds", "cancelled"},
          List.of((Map<String, Object>) data.get("summary")),
          lang);
      sheet(w, "details", SALES, (List<Map<String, Object>>) data.get("rows"), lang);
      return file(w, "QOR-" + archived);
    }
    if (to == null) to = today();
    if (from == null) from = to;
    range(from, to);
    sheet(
        w,
        "summary",
        new String[] {"orders", "sales", "revenue", "average", "refunds", "cancelled"},
        List.of(totals(from, to)),
        lang);
    sheet(w, "details", SALES, sales(from, to), lang);
    return file(w, "QOR-" + from + "-" + to);
  }

  static final String INVENTORY =
      """
      SELECT p.*,p.stock-p.reserved available,coalesce(m.sold,0) sold,coalesce(m.returned,0) returned,m.last_changed,m.actor
      FROM products p LEFT JOIN LATERAL (SELECT sum(stock_before-stock_after) FILTER(WHERE operation IN ('SHIPPED','COMPLETED')) sold,
      sum(stock_after-stock_before+damaged_after-damaged_before) FILTER(WHERE operation='RETURNED') returned,
      max(created_at) last_changed,(array_agg(actor ORDER BY id DESC))[1] actor FROM inventory_movements WHERE product_id=p.id) m ON true
      """;

  @GetMapping("/warehouse/export")
  Object stock(
      @RequestParam(defaultValue = "") String q,
      @RequestParam(defaultValue = "all") String kind,
      @RequestParam(defaultValue = "sku") String sort,
      @RequestParam(defaultValue = "kk") String lang)
      throws IOException {
    var f = new Operations.InventoryFilter(q, kind, sort);
    var rows = db.warehouse.queryForList(INVENTORY + f.predicate() + f.ordering(), f.search());
    var w = new XSSFWorkbook();
    sheet(w, "stock", STOCK, rows, lang);
    return file(w, "QOR-inventory");
  }
}
