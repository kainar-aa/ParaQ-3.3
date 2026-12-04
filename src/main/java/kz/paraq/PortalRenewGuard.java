package kz.paraq;

import java.time.*;
import jakarta.servlet.http.*;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.servlet.*;
import org.springframework.web.servlet.config.annotation.*;
import org.springframework.web.server.ResponseStatusException;

/** Retains the existing transactional renewal endpoint and rejects overdue loans before it runs. */
@Configuration
public class PortalRenewGuard implements WebMvcConfigurer {
  private final JdbcTemplate db;
  public PortalRenewGuard(JdbcTemplate db){this.db=db;}
  @Override public void addInterceptors(InterceptorRegistry registry){
    registry.addInterceptor(new HandlerInterceptor(){
      @Override public boolean preHandle(HttpServletRequest req,HttpServletResponse res,Object handler){
        if(!"POST".equals(req.getMethod())||req.getUserPrincipal()==null)return true;
        var matcher=java.util.regex.Pattern.compile("/api/reservations/(\\d+)/renew/?$").matcher(req.getRequestURI().substring(req.getContextPath().length()));
        if(!matcher.matches())return true;
        long rid;try{rid=Long.parseLong(matcher.group(1));}catch(NumberFormatException e){return true;}
        var dates=db.queryForList("SELECT r.due_day FROM reservations r JOIN app_users u ON u.id=r.user_id WHERE r.id=? AND u.username=? AND r.status='ISSUED'",rid,req.getUserPrincipal().getName());
        if(!dates.isEmpty()&&dates.getFirst().get("due_day") instanceof java.sql.Date due&&due.toLocalDate().isBefore(LocalDate.now(ZoneId.of("Asia/Almaty"))))
          throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Book is overdue. Contact the librarian.");
        return true;
      }
    }).addPathPatterns("/api/reservations/*/renew");
  }
}
