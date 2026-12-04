package kz.paraq;

import java.security.Principal;
import java.time.LocalDate;
import java.time.ZoneId;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.*;
import static org.hamcrest.Matchers.containsString;

@SpringBootTest(properties={"spring.datasource.url=jdbc:h2:mem:portalUpdateTest;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1","spring.sql.init.mode=always","PARAQ_ADMIN_USERNAME=","PARAQ_ADMIN_PASSWORD="})
@AutoConfigureMockMvc
class PortalUpdateTest {
  @Autowired JdbcTemplate db;
  @Autowired PortalController portal;
  @Autowired ReaderPassportController passport;
  @Autowired ReaderActivityController activity;
  @Autowired PasswordEncoder encoder;
  @Autowired MockMvc mvc;
  private Principal account(String username,String role){db.update("INSERT INTO app_users(username,full_name,password_hash,role) VALUES(?,?,?,?)",username,username,encoder.encode("TestPass123"),role);return ()->username;}
  private long uid(Principal p){return db.queryForObject("SELECT id FROM app_users WHERE username=?",Long.class,p.getName());}
  private long book(){return db.queryForObject("SELECT MIN(id) FROM books WHERE is_public=TRUE AND copies>0",Long.class);}
  private long online(){return db.queryForObject("SELECT MIN(id) FROM books WHERE is_public=TRUE AND content IS NOT NULL",Long.class);}
  private LocalDate today(){return LocalDate.now(ZoneId.of("Asia/Almaty"));}
  @Test void publicRoutesAndAuthorization() throws Exception {
    mvc.perform(get("/admin")).andExpect(status().isOk()).andExpect(content().string(containsString("/portal.js")));
    mvc.perform(get("/librarian")).andExpect(status().isOk());
    mvc.perform(get("/api/contact/people")).andExpect(status().isUnauthorized());
    mvc.perform(post("/api/admin/accounts/1/reset-password").with(user("reader").roles("READER")).with(csrf()).contentType("application/json").content("{}" )).andExpect(status().isForbidden());
  }
  @Test @Transactional void resetUsesHashAndChecksRole(){
    Principal admin=account("portal_admin_test","ADMIN"),reader=account("portal_reader_test","READER");
    long id=uid(reader);
    portal.reset(admin,id,new PortalController.ResetPassword("TestPass123","Changed123"));
    String hash=db.queryForObject("SELECT password_hash FROM app_users WHERE id=?",String.class,id);
    assertNotEquals("Changed123",hash);assertTrue(encoder.matches("Changed123",hash));assertFalse(encoder.matches("TestPass123",hash));
    assertThrows(ResponseStatusException.class,()->portal.reset(reader,uid(admin),new PortalController.ResetPassword("Changed123","Different123")));
  }
  @Test @Transactional void messagesArePrivateAndUnreadIsRecipientSpecific(){
    Principal reader=account("portal_chat_reader","READER"),other=account("portal_chat_other","READER"),staff=account("portal_chat_staff","LIBRARIAN");
    portal.send(reader,uid(staff),new PortalController.Message("Hello from reader"));
    assertEquals(1,((Number)portal.unread(staff).get("unread")).intValue());
    var rows=portal.messages(staff,uid(reader),Long.MAX_VALUE);assertEquals(1,rows.size());
    assertEquals("Hello from reader",rows.getFirst().get("body"));
    assertTrue(portal.messages(other,uid(staff),Long.MAX_VALUE).isEmpty());
    assertThrows(ResponseStatusException.class,()->portal.messages(other,uid(reader),Long.MAX_VALUE));
    portal.read(staff,uid(reader),new PortalController.ReadThrough(((Number)rows.getFirst().get("id")).longValue()));
    assertEquals(0,((Number)portal.unread(staff).get("unread")).intValue());
  }
  @Test @Transactional void renewOnceAndOverdueFilter(){
    Principal reader=account("portal_renew_reader","READER"),staff=account("portal_renew_staff","LIBRARIAN");long bid=book();
    db.update("INSERT INTO reservations(user_id,book_id,pickup_day,due_day,status) VALUES(?,?,?,?,'ISSUED')",uid(reader),bid,java.sql.Date.valueOf(today().minusDays(2)),java.sql.Date.valueOf(today().plusDays(5)));
    long rid=db.queryForObject("SELECT MAX(id) FROM reservations WHERE user_id=?",Long.class,uid(reader));
    assertEquals(today().plusDays(12).toString(),portal.renew(reader,rid).get("dueDay"));
    assertThrows(ResponseStatusException.class,()->portal.renew(reader,rid));
    db.update("UPDATE reservations SET due_day=?,renewed=FALSE WHERE id=?",java.sql.Date.valueOf(today().minusDays(1)),rid);
    assertTrue(portal.reservations(staff,"overdue").stream().anyMatch(x->((Number)x.get("id")).longValue()==rid));
    assertThrows(ResponseStatusException.class,()->portal.renew(reader,rid));
  }
  @Test @Transactional void progressNeverGoesBackAndWeeklyMissionsArePresent(){
    Principal reader=account("portal_progress_reader","READER");long bid=online();
    activity.save(reader,bid,new ReaderActivityController.Progress(70,0));
    assertEquals(70,((Number)activity.save(reader,bid,new ReaderActivityController.Progress(20,0)).get("percentage")).intValue());
    var status=passport.status(reader);assertEquals(6,((java.util.List<?>)status.get("weeklyQuests")).size());
    assertEquals(30,((java.util.List<?>)status.get("quests")).size());
    assertEquals(50,status.get("missionPoolSize"));
  }

  @Test @Transactional void printCompletionUnlocksOwnCapsuleWithoutReturningBook(){
    Principal reader=account("print_capsule_reader","READER"),other=account("print_capsule_other","READER");long bid=book();
    passport.createCapsule(reader,bid,new ReaderPassportController.Prediction("A prediction before reading the book"));
    assertThrows(ResponseStatusException.class,()->passport.finishPrint(reader,bid));
    db.update("INSERT INTO reservations(user_id,book_id,pickup_day,due_day,status) VALUES(?,?,?,?,'ISSUED')",uid(reader),bid,java.sql.Date.valueOf(today()),java.sql.Date.valueOf(today().plusDays(14)));
    assertThrows(ResponseStatusException.class,()->passport.finishPrint(other,bid));
    passport.finishPrint(reader,bid);passport.finishPrint(reader,bid);
    assertEquals("ISSUED",db.queryForObject("SELECT status FROM reservations WHERE user_id=? AND book_id=?",String.class,uid(reader),bid));
    assertEquals(1,db.queryForObject("SELECT COUNT(*) FROM passport_print_completion WHERE user_id=? AND book_id=?",Integer.class,uid(reader),bid));
    assertNotNull(db.queryForObject("SELECT opened_at FROM reading_capsules WHERE user_id=? AND book_id=?",java.sql.Timestamp.class,uid(reader),bid));
    passport.reflection(reader,bid,new ReaderPassportController.Reflection("My final thoughts about the book"));
    assertThrows(ResponseStatusException.class,()->passport.reflection(other,bid,new ReaderPassportController.Reflection("Not my capsule at all")));
  }
  @Test void recoveryPublicButAdministrationRestricted() throws Exception {
    mvc.perform(post("/api/auth/recovery/request").with(csrf()).contentType("application/json").content("{\"username\":\"nonexistent_recovery_user\",\"contact\":\"example@example.com\"}"))
      .andExpect(status().isOk()).andExpect(jsonPath("$.ticket").doesNotExist()).andExpect(jsonPath("$.status").value("PENDING"));
    mvc.perform(get("/contact")).andExpect(status().isOk());
    mvc.perform(post("/api/auth/recovery/request").with(csrf()).contentType("application/json").content("{\"topic\":\"GENERAL\",\"contact\":\"guest@example.com\",\"note\":\"How can I borrow a book?\"}"))
      .andExpect(status().isOk()).andExpect(jsonPath("$.ticket").doesNotExist());
    mvc.perform(post("/api/auth/recovery/status").with(csrf()).contentType("application/json").content("{}" )).andExpect(status().isUnauthorized());
    mvc.perform(get("/api/admin/recovery")).andExpect(status().isUnauthorized());
    mvc.perform(get("/api/admin/recovery").with(user("reader").roles("READER"))).andExpect(status().isForbidden());
    mvc.perform(post("/api/auth/recovery/request").contentType("application/json").content("{}" )).andExpect(status().isForbidden());
  }
}
