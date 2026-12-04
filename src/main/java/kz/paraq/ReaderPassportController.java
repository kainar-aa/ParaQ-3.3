package kz.paraq;

import java.security.Principal;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/passport")
public class ReaderPassportController {
  private final JdbcTemplate db;
  public ReaderPassportController(JdbcTemplate db){this.db=db;}
  private long viewer(Principal p){
    if(p==null)throw new ResponseStatusException(HttpStatus.UNAUTHORIZED,"Login required");
    var rows=db.queryForList("""
      SELECT id FROM app_users WHERE username=? AND active=TRUE AND deleted_at IS NULL
      AND (banned_until IS NULL OR banned_until < CURRENT_TIMESTAMP)
      """,p.getName());
    if(rows.isEmpty())throw new ResponseStatusException(HttpStatus.FORBIDDEN,"Account disabled");
    return ((Number)rows.get(0).get("id")).longValue();
  }
  private int count(String sql,Object...args){return db.queryForObject(sql,Integer.class,args);}
  private void validBook(long bookId){
    if(bookId<1||count("SELECT COUNT(*) FROM books WHERE id=? AND is_public=TRUE",bookId)==0)
      throw new ResponseStatusException(HttpStatus.NOT_FOUND,"Book not found");
  }
  private List<Map<String,Object>> completedBooks(long uid){
    return db.queryForList("""
      SELECT b.id FROM books b WHERE
        EXISTS(SELECT 1 FROM reading_progress p WHERE p.user_id=? AND p.book_id=b.id AND p.percentage>=100)
        OR EXISTS(SELECT 1 FROM reservations r WHERE r.user_id=? AND r.book_id=b.id AND r.status='RETURNED')
      """,uid,uid);
  }
  @GetMapping("/status") @Transactional
  public Map<String,Object> status(Principal p){
    long uid=viewer(p);PassportWeekly weekly=new PassportWeekly(db);weekly.lock(uid);
    db.update("""
      UPDATE reading_capsules SET opened_at=CURRENT_TIMESTAMP
      WHERE user_id=? AND opened_at IS NULL AND (
        EXISTS(SELECT 1 FROM reading_progress rp WHERE rp.user_id=reading_capsules.user_id
          AND rp.book_id=reading_capsules.book_id AND rp.percentage>=100)
        OR EXISTS(SELECT 1 FROM reservations r WHERE r.user_id=reading_capsules.user_id
          AND r.book_id=reading_capsules.book_id AND r.status='RETURNED'))
      """,uid);
    int started=count("SELECT COUNT(*) FROM reading_progress WHERE user_id=? AND percentage>0",uid);
    int finished=completedBooks(uid).size();
    int returned=count("SELECT COUNT(DISTINCT book_id) FROM reservations WHERE user_id=? AND status='RETURNED'",uid);
    int reviewed=count("SELECT COUNT(*) FROM reviews WHERE user_id=?",uid);
    int favorites=count("SELECT COUNT(*) FROM favorites WHERE user_id=?",uid);
    int written=count("SELECT COUNT(*) FROM reading_capsules WHERE user_id=?",uid);
    int opened=count("SELECT COUNT(*) FROM reading_capsules WHERE user_id=? AND opened_at IS NOT NULL",uid);
    int touched=count("""
      SELECT COUNT(*) FROM books b WHERE
        EXISTS(SELECT 1 FROM reading_progress rp WHERE rp.user_id=? AND rp.book_id=b.id AND rp.percentage>0)
        OR EXISTS(SELECT 1 FROM reservations r WHERE r.user_id=? AND r.book_id=b.id)
      """,uid,uid);
    List<Map<String,Object>> quests=new ArrayList<>();
    quest(quests,"start",started,1,30);quest(quests,"favorites",favorites,1,15);
    quest(quests,"review",reviewed,1,35);quest(quests,"finish",finished,1,100);
    quest(quests,"returned",returned,1,70);quest(quests,"capsule",written,1,40);
    quest(quests,"reveal",opened,1,60);quest(quests,"explorer",touched,3,90);
    quest(quests,"collector",finished,2,160);
    for(int i=0;i<quests.size();i++){
      var q=quests.get(i);int reward=((Number)q.get("xp")).intValue();
      if(weekly.lifetime(uid,(String)q.get("key"),Boolean.TRUE.equals(q.get("done")),reward)){
        var kept=new LinkedHashMap<String,Object>(q);kept.put("done",true);kept.put("current",q.get("target"));quests.set(i,kept);
      }
    }
    var weeklyQuests=weekly.quests(uid);int xp=weekly.total(uid);int level=1+xp/150;
    var books=db.queryForList("""
      SELECT b.id,b.title,b.title_kk,b.title_ru,b.title_en,b.author,
        CASE WHEN EXISTS(SELECT 1 FROM reading_progress rp WHERE rp.user_id=? AND rp.book_id=b.id AND rp.percentage>=100)
          OR EXISTS(SELECT 1 FROM reservations r WHERE r.user_id=? AND r.book_id=b.id AND r.status='RETURNED')
        THEN TRUE ELSE FALSE END AS finished,
        CASE WHEN c.user_id IS NULL THEN FALSE ELSE TRUE END AS capsule_exists,
        CASE WHEN c.opened_at IS NULL THEN FALSE ELSE TRUE END AS capsule_open,
        CASE WHEN c.opened_at IS NOT NULL THEN c.prediction ELSE NULL END AS prediction
      FROM books b LEFT JOIN reading_capsules c ON c.book_id=b.id AND c.user_id=?
      WHERE b.is_public=TRUE OR c.user_id IS NOT NULL ORDER BY b.id
      """,uid,uid,uid);
    var out=new LinkedHashMap<String,Object>();
    out.put("xp",xp);out.put("level",level);out.put("nextLevelXp",level*150);
    out.put("progressInLevel",xp%150);out.put("levelSize",150);
    out.put("finished",finished);out.put("started",started);out.put("returned",returned);
    out.put("capsulesWritten",written);out.put("capsulesOpened",opened);
    out.put("completedQuests",quests.stream().filter(q->Boolean.TRUE.equals(q.get("done"))).count());
    out.put("quests",quests);out.put("books",books);out.put("weeklyQuests",weeklyQuests);
    out.put("weekStart",PassportWeekly.week().toString());out.put("weekEnd",PassportWeekly.week().plusDays(6).toString());
    out.put("weeklyCompleted",weeklyQuests.stream().filter(q->Boolean.TRUE.equals(q.get("done"))).count());
    return out;
  }
  private void quest(List<Map<String,Object>> out,String key,int current,int target,int xp){
    out.add(Map.of("key",key,"current",Math.min(current,target),"target",target,"done",current>=target,"xp",xp));
  }
  public record Prediction(String text){}
  @PostMapping("/capsules/{bookId}") @Transactional
  public Map<String,Object> createCapsule(Principal p,@PathVariable long bookId,@RequestBody Prediction input){
    long uid=viewer(p);validBook(bookId);
    String text=input==null||input.text()==null?"":input.text().trim();
    if(text.length()<10||text.length()>800)throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Prediction must be 10–800 characters");
    db.queryForList("SELECT id FROM app_users WHERE id=? FOR UPDATE",uid);
    boolean done=count("""
      SELECT COUNT(*) FROM books b WHERE b.id=? AND (
        EXISTS(SELECT 1 FROM reading_progress rp WHERE rp.user_id=? AND rp.book_id=b.id AND rp.percentage>=100)
        OR EXISTS(SELECT 1 FROM reservations r WHERE r.user_id=? AND r.book_id=b.id AND r.status='RETURNED'))
      """,bookId,uid,uid)>0;
    if(done)throw new ResponseStatusException(HttpStatus.CONFLICT,"Book already completed");
    if(count("SELECT COUNT(*) FROM reading_capsules WHERE user_id=? AND book_id=?",uid,bookId)>0)
      throw new ResponseStatusException(HttpStatus.CONFLICT,"Capsule already exists for this book");
    db.update("INSERT INTO reading_capsules(user_id,book_id,prediction) VALUES(?,?,?)",uid,bookId,text);
    return Map.of("ok",true,"bookId",bookId);
  }
}
