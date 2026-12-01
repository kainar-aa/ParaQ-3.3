package kz.paraq;

import java.security.Principal;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest(properties={
  "spring.datasource.url=jdbc:h2:mem:passportTest;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1",
  "spring.sql.init.mode=always","PARAQ_ADMIN_USERNAME=","PARAQ_ADMIN_PASSWORD="
})
class ReaderPassportTest {
  @Autowired JdbcTemplate db;
  @Autowired ReaderPassportController passport;
  private Principal reader(String login){
    db.update("INSERT INTO app_users(username,full_name,password_hash,role) VALUES(?,?,?,'READER')",login,login,"test-hash");
    return ()->login;
  }
  private long userId(String login){return db.queryForObject("SELECT id FROM app_users WHERE username=?",Long.class,login);}
  private long bookId(){return db.queryForObject("SELECT id FROM books WHERE title='Romeo and Juliet'",Long.class);}
  @SuppressWarnings("unchecked")
  private Map<String,Object> book(Map<String,Object> status,long id){
    return ((List<Map<String,Object>>)status.get("books")).stream()
      .filter(b->((Number)b.get("id")).longValue()==id).findFirst().orElseThrow();
  }
  @Test @Transactional void predictionIsPrivateUntilBookFinished(){
    Principal alice=reader("passport_alice");Principal bob=reader("passport_bob");
    long bid=bookId();String note="I think Romeo will find a peaceful way out.";
    assertEquals(0,((Number)passport.status(alice).get("xp")).intValue());
    assertThrows(ResponseStatusException.class,()->passport.createCapsule(alice,bid,new ReaderPassportController.Prediction("short")));
    passport.createCapsule(alice,bid,new ReaderPassportController.Prediction(note));
    assertThrows(ResponseStatusException.class,()->passport.createCapsule(alice,bid,new ReaderPassportController.Prediction(note)));
    Map<String,Object> locked=book(passport.status(alice),bid);
    assertEquals(Boolean.TRUE,locked.get("capsule_exists"));
    assertEquals(Boolean.FALSE,locked.get("capsule_open"));
    assertNull(locked.get("prediction"));
    assertEquals(Boolean.FALSE,book(passport.status(bob),bid).get("capsule_exists"));
    db.update("INSERT INTO reading_progress(user_id,book_id,percentage) VALUES(?,?,100)",userId("passport_alice"),bid);
    Map<String,Object> open=book(passport.status(alice),bid);
    assertEquals(Boolean.TRUE,open.get("capsule_open"));
    assertEquals(note,open.get("prediction"));
    assertThrows(ResponseStatusException.class,()->passport.createCapsule(alice,bid,new ReaderPassportController.Prediction("Another future prediction")));
  }
  @Test @Transactional void questPointsFollowRealLibraryEvents(){
    Principal p=reader("passport_quest");long uid=userId("passport_quest"),bid=bookId();
    db.update("INSERT INTO favorites(user_id,book_id) VALUES(?,?)",uid,bid);
    db.update("INSERT INTO reading_progress(user_id,book_id,percentage) VALUES(?,?,35)",uid,bid);
    Map<String,Object> status=passport.status(p);
    assertEquals(45,((Number)status.get("xp")).intValue()); // started 30 + favorite 15
    assertEquals(0,((Number)status.get("finished")).intValue());
    db.update("UPDATE reading_progress SET percentage=100 WHERE user_id=? AND book_id=?",uid,bid);
    status=passport.status(p);
    assertEquals(145,((Number)status.get("xp")).intValue());
    assertEquals(1,((Number)status.get("finished")).intValue());
  }
}
