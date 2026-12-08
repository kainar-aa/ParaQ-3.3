package kz.qor;

import org.aopalliance.intercept.MethodInterceptor;
import org.springframework.aop.framework.ProxyFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.context.request.*;

/**
 * Binds the opaque login capability for exactly the PostgreSQL transaction executing a web query.
 */
final class SessionQueries {
  static JdbcTemplate wrap(JdbcTemplate underlying) {
    var tx = new TransactionTemplate(new DataSourceTransactionManager(underlying.getDataSource()));
    var proxy = new ProxyFactory(underlying);
    proxy.setProxyTargetClass(true);
    proxy.addAdvice(
        (MethodInterceptor)
            call -> {
              String name = call.getMethod().getName();
              if (!(name.startsWith("query")
                  || name.startsWith("update")
                  || name.startsWith("batch")
                  || name.equals("execute"))) return call.proceed();
              return tx.execute(
                  status -> {
                    underlying.queryForObject(
                        "SELECT set_config('qor.sid',?,true)", String.class, sessionKey());
                    try {
                      return call.proceed();
                    } catch (RuntimeException | Error ex) {
                      throw ex;
                    } catch (Throwable ex) {
                      throw new IllegalStateException(ex);
                    }
                  });
            });
    return (JdbcTemplate) proxy.getProxy();
  }

  private static String sessionKey() {
    if (RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes r) {
      var s = r.getRequest().getSession(false);
      if (s != null && s.getAttribute("qor.sid") instanceof java.util.UUID id) return id.toString();
    }
    return "";
  }
}
