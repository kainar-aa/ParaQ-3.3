package kz.qor;

import java.net.URI;
import java.nio.file.*;
import java.time.*;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.concurrent.TimeUnit;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

@Component
public class Backups {
  private final Db db;
  private final Path dir;
  private final URI uri;
  private final String host, port, database;

  public Backups(Db db, @Value("${qor.backup-dir}") String dir) {
    this.db = db;
    this.dir = Path.of(dir).toAbsolutePath().normalize();
    uri = URI.create(db.url.substring(5));
    host = uri.getHost();
    port = String.valueOf(uri.getPort() == -1 ? 5432 : uri.getPort());
    database = uri.getPath().substring(1);
  }

  private Path base() {
    try {
      Files.createDirectories(dir);
      return dir;
    } catch (Exception e) {
      throw Api.bad("Backup directory unavailable");
    }
  }

  public Path file(String name) {
    if (!name.matches("qor_[0-9]{8}_[0-9]{6}_[a-f0-9]{8}\\.dump"))
      throw Api.bad("Invalid backup name");
    Path p = base().resolve(name);
    if (!Files.isRegularFile(p)) throw Api.missing();
    return p;
  }

  public List<Map<String, Object>> list() {
    try (var s = Files.list(base())) {
      return s.filter(
              p -> p.getFileName().toString().matches("qor_[0-9]{8}_[0-9]{6}_[a-f0-9]{8}\\.dump"))
          .sorted(Comparator.reverseOrder())
          .map(
              p -> {
                try {
                  return Map.<String, Object>of(
                      "name", p.getFileName().toString(), "bytes", Files.size(p));
                } catch (Exception e) {
                  throw Api.bad("Cannot read backup");
                }
              })
          .toList();
    } catch (Exception e) {
      throw Api.bad("Cannot list backups");
    }
  }

  private List<String> conn(String command, String d) {
    return new ArrayList<>(
        List.of(command, "-h", host, "-p", port, "-U", "qor_backup", "-d", d, "-w"));
  }

  private void run(List<String> args) {
    Path log = null;
    try {
      log = Files.createTempFile(base(), "pg-", ".log");
      ProcessBuilder pb =
          new ProcessBuilder(args).redirectErrorStream(true).redirectOutput(log.toFile());
      pb.environment().put("PGPASSWORD", db.backupPassword);
      if (uri.getQuery() != null)
        for (String param : uri.getQuery().split("&"))
          if (param.startsWith("sslmode=")) pb.environment().put("PGSSLMODE", param.substring(8));
      Process p = pb.start();
      if (!p.waitFor(180, TimeUnit.SECONDS)) {
        p.destroyForcibly();
        throw Api.bad("PostgreSQL tool timed out");
      }
      if (p.exitValue() != 0)
        throw Api.bad("PostgreSQL tool failed; inspect server log / client installation");
    } catch (java.io.IOException e) {
      throw Api.bad("Install pg_dump and pg_restore (PostgreSQL 16+) and add to PATH");
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      throw Api.bad("Backup interrupted");
    } finally {
      if (log != null)
        try {
          Files.deleteIfExists(log);
        } catch (Exception ignored) {
        }
    }
  }

  private String hashSql(String t) {
    return "SELECT md5(COALESCE(string_agg(to_jsonb(x)::text, chr(10) ORDER BY"
               + " to_jsonb(x)::text),'')) FROM public."
        + t
        + " x";
  }

  public synchronized Map<String, Object> create() {
    String name =
        "qor_"
            + LocalDateTime.now(ZoneOffset.UTC)
                .format(DateTimeFormatter.ofPattern("yyyyMMdd_HHmmss"))
            + "_"
            + UUID.randomUUID().toString().substring(0, 8)
            + ".dump";
    Path path = base().resolve(name);
    try (var c = db.backup.getDataSource().getConnection()) {
      c.setAutoCommit(false);
      c.setTransactionIsolation(java.sql.Connection.TRANSACTION_REPEATABLE_READ);
      c.setReadOnly(true);
      String snap;
      var expected = new Properties();
      try (var s = c.createStatement()) {
        try (var r = s.executeQuery("SELECT pg_export_snapshot()")) {
          r.next();
          snap = r.getString(1);
        }
        var tables = new ArrayList<String>();
        try (var r =
            s.executeQuery(
                "SELECT tablename FROM pg_tables WHERE schemaname='public' ORDER BY 1")) {
          while (r.next()) {
            String t = r.getString(1);
            if (!t.matches("[a-z_][a-z0-9_]*")) throw Api.bad("Unsupported identifier");
            tables.add(t);
          }
        }
        for (String t : tables) {
          try (var r = s.executeQuery("SELECT count(*) FROM public." + t)) {
            r.next();
            expected.setProperty(t, r.getString(1));
          }
          try (var r = s.executeQuery(hashSql(t))) {
            r.next();
            expected.setProperty(t + ".hash", r.getString(1));
          }
        }
      }
      var args = conn("pg_dump", database);
      args.addAll(
          List.of(
              "-Fc",
              "--enable-row-security",
              "--no-owner",
              "--snapshot=" + snap,
              "-f",
              path.toString() + ".partial"));
      run(args);
      try (var out = Files.newOutputStream(base().resolve(name + ".counts"))) {
        expected.store(out, "Snapshot counts");
      }
      Files.move(Path.of(path.toString() + ".partial"), path, StandardCopyOption.ATOMIC_MOVE);
      c.commit();
      return Map.of("name", name, "bytes", Files.size(path));
    } catch (Exception e) {
      try {
        Files.deleteIfExists(Path.of(path.toString() + ".partial"));
        Files.deleteIfExists(path);
        Files.deleteIfExists(base().resolve(name + ".counts"));
      } catch (Exception ignored) {
      }
      if (e instanceof org.springframework.web.server.ResponseStatusException r) throw r;
      throw Api.bad("Backup failed");
    }
  }
}
