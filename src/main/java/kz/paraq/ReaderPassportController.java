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
        OR EXISTS(SELECT 1 FROM passport_print_completion pc WHERE pc.user_id=? AND pc.book_id=b.id)
        OR EXISTS(SELECT 1 FROM reservations r WHERE r.user_id=? AND r.book_id=b.id AND r.status='RETURNED'
          AND NOT EXISTS(SELECT 1 FROM audit_log a WHERE a.subject_type='RESERVATION' AND a.subject_id=r.id AND a.action='RETURN_BOOK' AND a.detail='LOST'))
      """,uid,uid,uid);
  }
  @GetMapping("/status") @Transactional
  public Map<String,Object> status(Principal p){
    long uid=viewer(p);PassportWeekly weekly=new PassportWeekly(db);weekly.lock(uid);
    db.update("""
      UPDATE reading_capsules SET opened_at=CURRENT_TIMESTAMP
      WHERE user_id=? AND opened_at IS NULL AND (
        EXISTS(SELECT 1 FROM reading_progress rp WHERE rp.user_id=reading_capsules.user_id
          AND rp.book_id=reading_capsules.book_id AND rp.percentage>=100)
        OR EXISTS(SELECT 1 FROM passport_print_completion pc WHERE pc.user_id=reading_capsules.user_id AND pc.book_id=reading_capsules.book_id)
        OR EXISTS(SELECT 1 FROM reservations r WHERE r.user_id=reading_capsules.user_id
          AND r.book_id=reading_capsules.book_id AND r.status='RETURNED'
          AND NOT EXISTS(SELECT 1 FROM audit_log a WHERE a.subject_type='RESERVATION' AND a.subject_id=r.id AND a.action='RETURN_BOOK' AND a.detail='LOST')))
      """,uid);
    int started=count("SELECT COUNT(*) FROM reading_progress WHERE user_id=? AND percentage>0",uid);
    int finished=completedBooks(uid).size();
    int returned=count("SELECT COUNT(DISTINCT r.book_id) FROM reservations r WHERE r.user_id=? AND r.status='RETURNED' AND NOT EXISTS(SELECT 1 FROM audit_log a WHERE a.subject_type='RESERVATION' AND a.subject_id=r.id AND a.action='RETURN_BOOK' AND a.detail='LOST')",uid);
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
    // 21 new lifetime milestones (30 total). Higher targets allow continuing with a growing catalog.
    int minutes=count("SELECT COALESCE(SUM(seconds_read),0) FROM passport_read_activity WHERE user_id=?",uid)/60;
    int days=count("SELECT COUNT(*) FROM (SELECT activity_day AS d FROM passport_read_activity WHERE user_id=? AND seconds_read>=15 UNION SELECT completed_day AS d FROM passport_print_completion WHERE user_id=?) AS reading_days",uid,uid);
    int reflections=count("SELECT COUNT(*) FROM reading_capsules WHERE user_id=? AND reflection_at IS NOT NULL",uid);
    quest(quests,"l_finish3",finished,3,120);quest(quests,"l_finish5",finished,5,180);quest(quests,"l_finish10",finished,10,300);
    quest(quests,"l_start3",started,3,70);quest(quests,"l_start5",started,5,110);
    quest(quests,"l_read10",minutes,10,60);quest(quests,"l_read30",minutes,30,100);quest(quests,"l_read60",minutes,60,150);quest(quests,"l_read180",minutes,180,250);
    quest(quests,"l_days3",days,3,60);quest(quests,"l_days7",days,7,100);quest(quests,"l_days14",days,14,160);quest(quests,"l_days30",days,30,300);
    quest(quests,"l_return2",returned,2,100);quest(quests,"l_return5",returned,5,180);
    quest(quests,"l_review3",reviewed,3,80);quest(quests,"l_review5",reviewed,5,120);
    quest(quests,"l_favorite3",favorites,3,45);quest(quests,"l_favorite5",favorites,5,70);
    quest(quests,"l_capsule3",written,3,100);quest(quests,"l_reflect2",reflections,2,100);
    for(int i=0;i<quests.size();i++){
      var q=quests.get(i);int reward=((Number)q.get("xp")).intValue();
      if(weekly.lifetime(uid,(String)q.get("key"),Boolean.TRUE.equals(q.get("done")),reward)){
        var kept=new LinkedHashMap<String,Object>(q);kept.put("done",true);kept.put("current",q.get("target"));quests.set(i,kept);
      }
    }
    var weeklyQuests=weekly.quests(uid);int xp=weekly.total(uid);int level=1+xp/150;
    var books=db.queryForList("""
      SELECT b.id,b.title,b.title_kk,b.title_ru,b.title_en,b.author,b.copies,b.is_public,
        CASE WHEN b.content IS NOT NULL OR EXISTS(SELECT 1 FROM book_translations bt WHERE bt.book_id=b.id) THEN TRUE ELSE FALSE END AS online,
        COALESCE((SELECT rp.percentage FROM reading_progress rp WHERE rp.user_id=? AND rp.book_id=b.id),0) AS online_progress,
        CASE WHEN EXISTS(SELECT 1 FROM passport_print_completion pc WHERE pc.user_id=? AND pc.book_id=b.id) THEN TRUE ELSE FALSE END AS print_confirmed,
        CASE WHEN EXISTS(SELECT 1 FROM reservations r WHERE r.user_id=? AND r.book_id=b.id AND r.status='RETURNED'
          AND NOT EXISTS(SELECT 1 FROM audit_log a WHERE a.subject_type='RESERVATION' AND a.subject_id=r.id AND a.action='RETURN_BOOK' AND a.detail='LOST')) THEN TRUE ELSE FALSE END AS print_returned,
        (SELECT MAX(r.id) FROM reservations r WHERE r.user_id=? AND r.book_id=b.id AND r.status='ISSUED') AS active_loan_id,
        (SELECT MAX(r.due_day) FROM reservations r WHERE r.user_id=? AND r.book_id=b.id AND r.status='ISSUED') AS due_day,
        CASE WHEN EXISTS(SELECT 1 FROM reservations r WHERE r.user_id=? AND r.book_id=b.id AND r.status IN ('RESERVED','READY')) THEN TRUE ELSE FALSE END AS print_reserved,
        CASE WHEN c.user_id IS NULL THEN FALSE ELSE TRUE END AS capsule_exists,
        CASE WHEN c.opened_at IS NULL THEN FALSE ELSE TRUE END AS capsule_open,
        c.created_at AS capsule_created_at,c.opened_at AS capsule_opened_at,
        CASE WHEN c.opened_at IS NOT NULL THEN c.prediction ELSE NULL END AS prediction,
        CASE WHEN c.opened_at IS NOT NULL THEN c.reflection ELSE NULL END AS reflection,c.reflection_at
      FROM books b LEFT JOIN reading_capsules c ON c.book_id=b.id AND c.user_id=?
      WHERE b.is_public=TRUE OR c.user_id IS NOT NULL ORDER BY b.id
      """,uid,uid,uid,uid,uid,uid,uid);
    for(var book:books){
      boolean paper=Boolean.TRUE.equals(book.get("print_confirmed"))||Boolean.TRUE.equals(book.get("print_returned"));
      int progress=((Number)book.get("online_progress")).intValue();
      book.put("finished",paper||progress>=100);book.put("completion_progress",paper?100:progress);
    }
    var out=new LinkedHashMap<String,Object>();
    out.put("xp",xp);out.put("level",level);out.put("nextLevelXp",level*150);
    out.put("progressInLevel",xp%150);out.put("levelSize",150);
    out.put("finished",finished);out.put("started",started);out.put("returned",returned);
    out.put("capsulesWritten",written);out.put("capsulesOpened",opened);
    out.put("completedQuests",quests.stream().filter(q->Boolean.TRUE.equals(q.get("done"))).count());
    out.put("quests",quests);out.put("books",books);out.put("weeklyQuests",weeklyQuests);
    out.put("weekStart",PassportWeekly.week().toString());out.put("weekEnd",PassportWeekly.week().plusDays(6).toString());
    out.put("weeklyCompleted",weeklyQuests.stream().filter(q->Boolean.TRUE.equals(q.get("done"))).count());
    out.put("missionPoolSize",50);out.put("weeklyPoolSize",20);out.put("readingMinutes",minutes);out.put("readingDays",days);out.put("reflectionsWritten",reflections);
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
        OR EXISTS(SELECT 1 FROM passport_print_completion pc WHERE pc.user_id=? AND pc.book_id=b.id)
        OR EXISTS(SELECT 1 FROM reservations r WHERE r.user_id=? AND r.book_id=b.id AND r.status='RETURNED'
          AND NOT EXISTS(SELECT 1 FROM audit_log a WHERE a.subject_type='RESERVATION' AND a.subject_id=r.id AND a.action='RETURN_BOOK' AND a.detail='LOST')))
      """,bookId,uid,uid,uid)>0;
    if(done)throw new ResponseStatusException(HttpStatus.CONFLICT,"Book already completed");
    if(count("SELECT COUNT(*) FROM reading_capsules WHERE user_id=? AND book_id=?",uid,bookId)>0)
      throw new ResponseStatusException(HttpStatus.CONFLICT,"Capsule already exists for this book");
    db.update("INSERT INTO reading_capsules(user_id,book_id,prediction) VALUES(?,?,?)",uid,bookId,text);
    new PassportWeekly(db).quests(uid);
    return Map.of("ok",true,"bookId",bookId);
  }
  /** A reader can attest completion only for an actually issued paper copy. This never returns a loan. */
  @PostMapping("/print/{bookId}/finish") @Transactional
  public Map<String,Object> finishPrint(Principal p,@PathVariable long bookId){
    long uid=viewer(p);PassportWeekly weekly=new PassportWeekly(db);weekly.lock(uid);
    if(count("SELECT COUNT(*) FROM passport_print_completion WHERE user_id=? AND book_id=?",uid,bookId)>0)return Map.of("ok",true,"percentage",100);
    var loans=db.queryForList("SELECT id FROM reservations WHERE user_id=? AND book_id=? AND status='ISSUED' ORDER BY id DESC LIMIT 1 FOR UPDATE",uid,bookId);
    if(loans.isEmpty())throw new ResponseStatusException(HttpStatus.CONFLICT,"An issued paper book is required");
    if(completedBooks(uid).stream().anyMatch(b->((Number)b.get("id")).longValue()==bookId))return Map.of("ok",true,"percentage",100);
    long rid=((Number)loans.getFirst().get("id")).longValue();
    db.update("INSERT INTO passport_print_completion(user_id,book_id,reservation_id,completed_day) VALUES(?,?,?,?)",uid,bookId,rid,java.sql.Date.valueOf(PassportWeekly.today()));
    db.update("UPDATE reading_capsules SET opened_at=CURRENT_TIMESTAMP WHERE user_id=? AND book_id=? AND opened_at IS NULL",uid,bookId);
    weekly.quests(uid);return Map.of("ok",true,"percentage",100);
  }
  public record Reflection(String text){}
  @PutMapping("/capsules/{bookId}/reflection") @Transactional
  public Map<String,Object> reflection(Principal p,@PathVariable long bookId,@RequestBody Reflection input){
    long uid=viewer(p);PassportWeekly weekly=new PassportWeekly(db);weekly.lock(uid);
    String text=input==null||input.text()==null?"":input.text().trim();
    if(text.length()<10||text.length()>2000)throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Reflection must be 10–2000 characters");
    // A reflection can be edited, but its first completion date stays fixed (no repeated XP).
    int changed=db.update("UPDATE reading_capsules SET reflection=?,reflection_at=COALESCE(reflection_at,CURRENT_TIMESTAMP) WHERE user_id=? AND book_id=? AND opened_at IS NOT NULL",text,uid,bookId);
    if(changed==0)throw new ResponseStatusException(HttpStatus.CONFLICT,"Open the capsule before writing a reflection");
    weekly.quests(uid);return Map.of("ok",true);
  }
}
