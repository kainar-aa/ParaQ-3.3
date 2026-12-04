package kz.paraq;
import java.security.Principal;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/reader")
public class ReaderActivityController {
  private final JdbcTemplate db;
  public ReaderActivityController(JdbcTemplate db){this.db=db;}
  public record Progress(int percentage,int activitySeconds){}
  @PutMapping("/activity/{bid}") @Transactional
  public Map<String,Object> save(Principal p,@PathVariable long bid,@RequestBody Progress x){
    if(p==null)throw new ResponseStatusException(HttpStatus.UNAUTHORIZED,"Login required");
    if(x==null||x.percentage()<0||x.percentage()>100||x.activitySeconds()<0||x.activitySeconds()>15)throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Invalid reading progress");
    var users=db.queryForList("SELECT id FROM app_users WHERE username=? AND active=TRUE AND deleted_at IS NULL AND (banned_until IS NULL OR banned_until<CURRENT_TIMESTAMP)",p.getName());
    if(users.isEmpty())throw new ResponseStatusException(HttpStatus.FORBIDDEN,"Account disabled");
    long uid=((Number)users.getFirst().get("id")).longValue();
    Integer available=db.queryForObject("SELECT COUNT(*) FROM books b WHERE id=? AND is_public=TRUE AND (content IS NOT NULL OR EXISTS(SELECT 1 FROM book_translations t WHERE t.book_id=b.id))",Integer.class,bid);
    if(available==null||available==0)throw new ResponseStatusException(HttpStatus.NOT_FOUND,"Book not available");
    PassportWeekly weekly=new PassportWeekly(db);weekly.lock(uid);
    var rows=db.queryForList("SELECT percentage FROM reading_progress WHERE user_id=? AND book_id=?",uid,bid);
    int best=rows.isEmpty()?0:((Number)rows.getFirst().get("percentage")).intValue();
    if(rows.isEmpty())db.update("INSERT INTO reading_progress(user_id,book_id,percentage) VALUES(?,?,?)",uid,bid,x.percentage());
    else if(x.percentage()>best)db.update("UPDATE reading_progress SET percentage=?,updated_at=CURRENT_TIMESTAMP WHERE user_id=? AND book_id=?",x.percentage(),uid,bid);
    weekly.read(uid,bid,x.activitySeconds());weekly.quests(uid);
    return Map.of("ok",true,"percentage",Math.max(best,x.percentage()));
  }
}
