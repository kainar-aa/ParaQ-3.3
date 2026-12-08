package kz.qor;

import java.util.*;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/catalog")
class Catalog {
  final Db db;
  final NamedParameterJdbcTemplate jdbc;

  Catalog(Db db) {
    this.db = db;
    jdbc = new NamedParameterJdbcTemplate(db.app);
  }

  static final String COLUMNS =
      """
      p.id,p.sku,p.name,p.brand,p.price,p.stock-p.reserved available,p.storage,p.ram,p.color,p.display,p.chip,p.camera,p.os,
      coalesce((SELECT '/api/images/'||id FROM product_images WHERE product_id=p.id ORDER BY id LIMIT 1),p.image) image,
      p.source_url,p.box_contents,p.warranty,p.description,p.low_threshold,p.created_at,coalesce(s.sold,0) sold
      """;
  static final String FROM =
      """
      FROM products p LEFT JOIN public.product_sales s ON s.product_id=p.id WHERE p.active
      """;

  @GetMapping
  Object catalog(@RequestParam Map<String, String> f) {
    var bind = new HashMap<String, Object>();
    StringBuilder where = new StringBuilder(FROM);
    for (var k : List.of("brand", "storage", "ram", "color", "os"))
      if (!f.getOrDefault(k, "").isBlank()) {
        where.append(" AND p.").append(k).append("=:").append(k);
        bind.put(k, f.get(k));
      }
    if (!f.getOrDefault("q", "").isBlank()) {
      where.append(" AND concat_ws(' ',p.name,p.brand,p.sku) ILIKE :q");
      bind.put("q", "%" + f.get("q") + "%");
    }
    if ("true".equals(f.get("available"))) where.append(" AND p.stock>p.reserved");
    if ("true".equals(f.get("soldOnly"))) where.append(" AND s.sold>0");
    for (var k : List.of("min", "max"))
      if (!f.getOrDefault(k, "").isBlank()) {
        where.append(" AND p.price").append(k.equals("min") ? ">=" : "<=").append(":").append(k);
        bind.put(k, Long.parseLong(f.get(k)));
      }
    if (f.containsKey("ids")) {
      String ids = f.get("ids");
      if (ids.isEmpty()) return Map.of("rows", List.of(), "total", 0);
      var keys = Arrays.stream(ids.split(",")).limit(250).map(Long::valueOf).toList();
      where.append(" AND p.id IN (:ids)");
      bind.put("ids", keys);
    }
    String sort =
        switch (f.getOrDefault("sort", "default")) {
          case "asc" -> "p.price";
          case "desc" -> "p.price DESC";
          case "bySales" -> "coalesce(s.sold,0) DESC";
          case "byName" -> "p.name";
          case "byNew" -> "p.created_at DESC,p.id DESC";
          default -> "p.id";
        };
    int size = Math.clamp(Integer.parseInt(f.getOrDefault("size", "12")), 1, 250),
        page = Math.clamp(Integer.parseInt(f.getOrDefault("page", "1")), 1, 1000000);
    int total = jdbc.queryForObject("SELECT count(*) " + where, bind, Integer.class);
    page = Math.min(page, Math.max(1, (total + size - 1) / size));
    bind.put("size", size);
    bind.put("offset", (page - 1) * size);
    return Map.of(
        "rows",
        jdbc.queryForList(
            "SELECT "
                + COLUMNS
                + " "
                + where
                + " ORDER BY "
                + sort
                + ",p.id LIMIT :size OFFSET :offset",
            bind),
        "total",
        total,
        "page",
        page);
  }

  @GetMapping("/facets")
  Object facets() {
    var out = new LinkedHashMap<String, Object>();
    for (var k : List.of("brand", "storage", "ram", "color", "os"))
      out.put(
          k,
          db.app.queryForList(
              "SELECT DISTINCT " + k + " FROM products WHERE active AND " + k + "<>'' ORDER BY 1",
              String.class));
    return out;
  }
}
