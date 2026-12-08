package kz.qor;

import java.util.Map;
import java.util.function.Supplier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

@Component
public class Db {
  public final JdbcTemplate app, manager, warehouse, backup;
  public final String url, backupPassword;
  private final Map<JdbcTemplate, TransactionTemplate> transactions;

  public Db(
      @Value("${qor.url}") String url,
      @Value("${qor.app-password}") String ap,
      @Value("${qor.manager-password}") String mp,
      @Value("${qor.warehouse-password}") String wp,
      @Value("${qor.backup-password}") String bp) {
    this.url = url;
    backupPassword = bp;
    app = jdbc(url, "qor_app", ap);
    manager = jdbc(url, "qor_manager", mp);
    warehouse = jdbc(url, "qor_warehouse", wp);
    backup = jdbc(url, "qor_backup", bp);
    transactions =
        Map.of(app, tx(app), manager, tx(manager), warehouse, tx(warehouse), backup, tx(backup));
  }

  private JdbcTemplate jdbc(String url, String user, String pass) {
    var ds = new com.zaxxer.hikari.HikariDataSource();
    ds.setJdbcUrl(url);
    ds.setUsername(user);
    ds.setPassword(pass);
    ds.setMaximumPoolSize(user.equals("qor_app") ? 4 : user.equals("qor_backup") ? 1 : 2);
    ds.setMinimumIdle(0);
    ds.setConnectionTimeout(8000);
    ds.setPoolName(user);
    var jdbc = new JdbcTemplate(ds);
    return user.equals("qor_app") ? SessionQueries.wrap(jdbc) : jdbc;
  }

  private TransactionTemplate tx(JdbcTemplate j) {
    return new TransactionTemplate(new DataSourceTransactionManager(j.getDataSource()));
  }

  @jakarta.annotation.PreDestroy
  void stop() {
    for (var j : transactions.keySet()) {
      var ds = j.getDataSource();
      ((com.zaxxer.hikari.HikariDataSource) ds).close();
    }
  }

  public <T> T write(JdbcTemplate j, String actor, String reason, Supplier<T> operation) {
    return transactions
        .get(j)
        .execute(
            status -> {
              j.queryForObject("SELECT set_config('qor.actor',?,true)", String.class, actor);
              j.queryForObject(
                  "SELECT set_config('qor.reason',?,true)",
                  String.class,
                  reason == null ? "" : reason);
              return operation.get();
            });
  }

  public void event(String actor, String action, String detail) {
    app.update(
        "INSERT INTO security_log(actor,action,detail) VALUES(?,?,?)", actor, action, detail);
  }
}
