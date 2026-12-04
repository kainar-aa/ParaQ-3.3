package kz.paraq;

import java.time.*;
import java.time.temporal.ChronoUnit;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;

/** Called inside the caller's transaction, with the app_users row locked. */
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
  /** Heartbeats can earn at most real elapsed seconds, at most 15 per call. */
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
  List<Map<String,Object>> quests(long uid){
    LocalDate start=week(),end=start.plusDays(7);
    var from=date(start);var until=date(end);
    int cycle=(int)Math.floorMod(ChronoUnit.WEEKS.between(LIFETIME,start),3);
    int days=count("SELECT COUNT(DISTINCT activity_day) FROM passport_read_activity WHERE user_id=? AND activity_day>=? AND activity_day<? AND seconds_read>=15",uid,from,until);
    int seconds=count("SELECT COALESCE(SUM(seconds_read),0) FROM passport_read_activity WHERE user_id=? AND activity_day>=? AND activity_day<?",uid,from,until);
    int books=count("SELECT COUNT(*) FROM (SELECT book_id FROM passport_read_activity WHERE user_id=? AND activity_day>=? AND activity_day<? GROUP BY book_id HAVING SUM(seconds_read)>=15) AS activity_books",uid,from,until);
    List<Map<String,Object>> out=new ArrayList<>();
    quest(out,uid,start,"weekly_days",days,cycle==0?1:2,40);
    quest(out,uid,start,"weekly_minutes",seconds/60,cycle==0?2:cycle==1?3:5,70);
    quest(out,uid,start,"weekly_books",books,cycle==1?1:2,50);
    return out;
  }
  private void quest(List<Map<String,Object>> out,long uid,LocalDate start,String key,int current,int target,int xp){
    if(current>=target)reward(uid,start,key,xp);
    boolean done=count("SELECT COUNT(*) FROM passport_rewards WHERE user_id=? AND period_start=? AND quest_key=?",uid,date(start),key)>0;
    out.add(Map.of("key",key,"current",done?target:Math.min(current,target),"target",target,"done",done,"xp",xp));
  }
}
