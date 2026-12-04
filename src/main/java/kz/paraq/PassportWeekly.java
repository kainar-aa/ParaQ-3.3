package kz.paraq;

import java.time.*;
import java.time.temporal.ChronoUnit;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;

/** All reward writes are serialized with the user's row lock. */
final class PassportWeekly {
  private static final ZoneId ZONE=ZoneId.of("Asia/Almaty");
  private static final LocalDate LIFETIME=LocalDate.of(1970,1,5);
  private final JdbcTemplate db;
  PassportWeekly(JdbcTemplate db){this.db=db;}
  static LocalDate weekOf(LocalDate day){return day.minusDays(day.getDayOfWeek().getValue()-1L);}
  static LocalDate today(){return LocalDate.now(ZONE);}
  static LocalDate week(){return weekOf(today());}
  void lock(long uid){db.queryForList("SELECT id FROM app_users WHERE id=? FOR UPDATE",uid);}
  private java.sql.Date date(LocalDate d){return java.sql.Date.valueOf(d);}
  private java.sql.Timestamp timestamp(LocalDate d){return java.sql.Timestamp.from(d.atStartOfDay(ZONE).toInstant());}
  private int count(String sql,Object... args){Integer n=db.queryForObject(sql,Integer.class,args);return n==null?0:n;}
  private void reward(long uid,LocalDate period,String key,int xp){
    if(count("SELECT COUNT(*) FROM passport_rewards WHERE user_id=? AND period_start=? AND quest_key=?",uid,date(period),key)==0)
      db.update("INSERT INTO passport_rewards(user_id,period_start,quest_key,xp) VALUES(?,?,?,?)",uid,date(period),key,xp);
  }
  boolean lifetime(long uid,String key,boolean done,int xp){
    if(done)reward(uid,LIFETIME,key,xp);
    db.update("UPDATE passport_rewards SET xp=? WHERE user_id=? AND period_start=? AND quest_key=? AND xp<?",xp,uid,date(LIFETIME),key,xp);
    return count("SELECT COUNT(*) FROM passport_rewards WHERE user_id=? AND period_start=? AND quest_key=?",uid,date(LIFETIME),key)>0;
  }
  int total(long uid){return count("SELECT COALESCE(SUM(xp),0) FROM passport_rewards WHERE user_id=?",uid);}
  /** Keep the existing heartbeat limit; simultaneous tabs cannot multiply rewards. */
  void read(long uid,long bid,int requested){
    if(requested<=0)return;
    long now=System.currentTimeMillis();
    Long last=db.queryForObject("SELECT MAX(last_tick_ms) FROM passport_read_activity WHERE user_id=?",Long.class,uid);
    int credited=Math.min(15,Math.min(requested,last==null?15:(int)Math.min(15,Math.max(0,(now-last)/1000))));
    if(credited<1)return;
    var day=date(today());
    int rows=db.update("UPDATE passport_read_activity SET seconds_read=seconds_read+?,last_tick_ms=? WHERE user_id=? AND activity_day=? AND book_id=?",credited,now,uid,day,bid);
    if(rows==0)db.update("INSERT INTO passport_read_activity(user_id,activity_day,book_id,seconds_read,last_tick_ms) VALUES(?,?,?,?,?)",uid,day,bid,credited,now);
  }
  private record Goal(String key,int current,int target,int xp){}
  static final List<String> ROTATING_KEYS=List.of("w_read10","w_read20","w_days3","w_days4","w_books3","w_finish1","w_finish2","w_print1","w_return1","w_capsule1","w_reflect1","w_day3min","w_day5min","w_two_sessions","w_two_books2min","w_days5","w_book5min");
  /** 3 familiar goals + 3 rotating goals, drawn from a pool of 20. */
  static List<String> rotating(LocalDate start){
    int offset=(int)Math.floorMod(ChronoUnit.WEEKS.between(LIFETIME,start)*3,ROTATING_KEYS.size());
    return List.of(ROTATING_KEYS.get(offset),ROTATING_KEYS.get((offset+1)%ROTATING_KEYS.size()),ROTATING_KEYS.get((offset+2)%ROTATING_KEYS.size()));
  }
  List<Map<String,Object>> quests(long uid){
    LocalDate current=week();
    var saved=db.queryForList("SELECT last_week FROM passport_week_cursor WHERE user_id=?",uid);
    LocalDate cursor=saved.isEmpty()?current:((java.sql.Date)saved.getFirst().get("last_week")).toLocalDate();
    // Reconcile missed weeks from durable events; don't grant new quests for periods before upgrade.
    for(LocalDate period=cursor;period.isBefore(current);period=period.plusWeeks(1)) evaluate(uid,period);
    if(saved.isEmpty())db.update("INSERT INTO passport_week_cursor(user_id,last_week) VALUES(?,?)",uid,date(current));
    else if(cursor.isBefore(current))db.update("UPDATE passport_week_cursor SET last_week=? WHERE user_id=?",date(current),uid);
    return evaluate(uid,current);
  }
  private List<Map<String,Object>> evaluate(long uid,LocalDate start){
    var from=date(start);var until=date(start.plusDays(7));var ts=timestamp(start);var end=timestamp(start.plusDays(7));
    int cycle=(int)Math.floorMod(ChronoUnit.WEEKS.between(LIFETIME,start),3);
    // Reading days and different books accept verified loan-linked print completion too.
    int days=count("""
      SELECT COUNT(*) FROM (SELECT activity_day AS d FROM passport_read_activity WHERE user_id=? AND activity_day>=? AND activity_day<? AND seconds_read>=15
      UNION SELECT completed_day AS d FROM passport_print_completion WHERE user_id=? AND completed_day>=? AND completed_day<?) AS days_read
      """,uid,from,until,uid,from,until);
    int seconds=count("SELECT COALESCE(SUM(seconds_read),0) FROM passport_read_activity WHERE user_id=? AND activity_day>=? AND activity_day<?",uid,from,until);
    int books=count("""
      SELECT COUNT(*) FROM (SELECT book_id FROM passport_read_activity WHERE user_id=? AND activity_day>=? AND activity_day<? GROUP BY book_id HAVING SUM(seconds_read)>=15
      UNION SELECT book_id FROM passport_print_completion WHERE user_id=? AND completed_day>=? AND completed_day<?) AS activity_books
      """,uid,from,until,uid,from,until);
    int finished=count("""
      SELECT COUNT(*) FROM (SELECT book_id FROM reading_progress WHERE user_id=? AND percentage>=100 AND updated_at>=? AND updated_at<?
      UNION SELECT book_id FROM passport_print_completion WHERE user_id=? AND completed_day>=? AND completed_day<?
      UNION SELECT r.book_id FROM reservations r WHERE r.user_id=? AND r.status='RETURNED' AND r.updated_at>=? AND r.updated_at<? AND NOT EXISTS(SELECT 1 FROM audit_log a WHERE a.subject_type='RESERVATION' AND a.subject_id=r.id AND a.action='RETURN_BOOK' AND a.detail='LOST')) AS finished_books
      """,uid,ts,end,uid,from,until,uid,ts,end);
    int print=count("""
      SELECT COUNT(*) FROM (SELECT book_id FROM passport_print_completion WHERE user_id=? AND completed_day>=? AND completed_day<?
      UNION SELECT r.book_id FROM reservations r WHERE r.user_id=? AND r.status='RETURNED' AND r.updated_at>=? AND r.updated_at<? AND NOT EXISTS(SELECT 1 FROM audit_log a WHERE a.subject_type='RESERVATION' AND a.subject_id=r.id AND a.action='RETURN_BOOK' AND a.detail='LOST')) AS print_books
      """,uid,from,until,uid,ts,end);
    int returns=count("SELECT COUNT(DISTINCT r.book_id) FROM reservations r WHERE r.user_id=? AND r.status='RETURNED' AND r.updated_at>=? AND r.updated_at<? AND NOT EXISTS(SELECT 1 FROM audit_log a WHERE a.subject_type='RESERVATION' AND a.subject_id=r.id AND a.action='RETURN_BOOK' AND a.detail='LOST')",uid,ts,end);
    int capsules=count("SELECT COUNT(*) FROM reading_capsules WHERE user_id=? AND created_at>=? AND created_at<?",uid,ts,end);
    int reflections=count("SELECT COUNT(*) FROM reading_capsules WHERE user_id=? AND reflection_at>=? AND reflection_at<?",uid,ts,end);
    int maxDay=count("SELECT COALESCE(MAX(n),0) FROM (SELECT SUM(seconds_read) AS n FROM passport_read_activity WHERE user_id=? AND activity_day>=? AND activity_day<? GROUP BY activity_day) AS daily",uid,from,until);
    int daySessions=count("SELECT COUNT(*) FROM (SELECT activity_day FROM passport_read_activity WHERE user_id=? AND activity_day>=? AND activity_day<? GROUP BY activity_day HAVING SUM(seconds_read)>=60) AS sessions",uid,from,until);
    int books2min=count("SELECT COUNT(*) FROM (SELECT book_id FROM passport_read_activity WHERE user_id=? AND activity_day>=? AND activity_day<? GROUP BY book_id HAVING SUM(seconds_read)>=120) AS sessions",uid,from,until);
    int maxBook=count("SELECT COALESCE(MAX(n),0) FROM (SELECT SUM(seconds_read) AS n FROM passport_read_activity WHERE user_id=? AND activity_day>=? AND activity_day<? GROUP BY book_id) AS per_book",uid,from,until);
    List<Goal> base=List.of(new Goal("weekly_days",days,cycle==0?1:2,40),new Goal("weekly_minutes",seconds/60,cycle==0?2:cycle==1?3:5,70),new Goal("weekly_books",books,cycle==1?1:2,50));
    List<Goal> pool=List.of(new Goal("w_read10",seconds/60,10,80),new Goal("w_read20",seconds/60,20,120),new Goal("w_days3",days,3,80),new Goal("w_days4",days,4,100),new Goal("w_books3",books,3,90),new Goal("w_finish1",finished,1,100),new Goal("w_finish2",finished,2,160),new Goal("w_print1",print,1,90),new Goal("w_return1",returns,1,70),new Goal("w_capsule1",capsules,1,45),new Goal("w_reflect1",reflections,1,60),new Goal("w_day3min",maxDay/60,3,45),new Goal("w_day5min",maxDay/60,5,60),new Goal("w_two_sessions",daySessions,2,60),new Goal("w_two_books2min",books2min,2,80),new Goal("w_days5",days,5,120),new Goal("w_book5min",maxBook/60,5,60));
    List<Map<String,Object>> out=new ArrayList<>();
    for(Goal g:base)quest(out,uid,start,g);
    for(String key:rotating(start))quest(out,uid,start,pool.stream().filter(g->g.key.equals(key)).findFirst().orElseThrow());
    return out;
  }
  private void quest(List<Map<String,Object>> out,long uid,LocalDate start,Goal g){
    if(g.current>=g.target)reward(uid,start,g.key,g.xp);
    boolean done=count("SELECT COUNT(*) FROM passport_rewards WHERE user_id=? AND period_start=? AND quest_key=?",uid,date(start),g.key)>0;
    out.add(Map.of("key",g.key,"current",done?g.target:Math.min(g.current,g.target),"target",g.target,"done",done,"xp",g.xp));
  }
}
