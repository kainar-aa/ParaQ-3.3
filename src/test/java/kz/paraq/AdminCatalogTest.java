package kz.paraq;

import java.security.Principal;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest(properties={"spring.datasource.url=jdbc:h2:mem:catalog41;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1","spring.sql.init.mode=always","PARAQ_ADMIN_USERNAME=","PARAQ_ADMIN_PASSWORD="})
@Transactional
class AdminCatalogTest {
  @Autowired JdbcTemplate db;
  @Autowired AdminCatalogController catalog;
  @Autowired ReaderPassportController passport;
  @Autowired PasswordEncoder encoder;
  private Principal account(String login,String role){db.update("INSERT INTO app_users(username,full_name,password_hash,role) VALUES(?,?,?,?)",login,login,encoder.encode("TestPass123"),role);return ()->login;}
  private long uid(Principal p){return db.queryForObject("SELECT id FROM app_users WHERE username=?",Long.class,p.getName());}
  private AdminCatalogController.BookInput input(String title){return new AdminCatalogController.BookInput(title,"","","","Author","Other","kk","Description","",2,true);}
  private MockMultipartFile txt(String field,String text){return new MockMultipartFile(field,"book.txt","text/plain",text.getBytes(StandardCharsets.UTF_8));}
  private long save(Principal p,String title)throws Exception{return ((Number)catalog.save(p,0,input(title),txt("file","Original content"),txt("kkFile","Қазақша мәтін"),null,null).get("id")).longValue();}
  @Test void savesAndEditsFilesTogetherAndKeepsExistingFileWhenOmitted()throws Exception{
    Principal admin=account("test41_admin1","ADMIN");long bid=save(admin,"New test book");
    assertEquals("Original content",new String(db.queryForObject("SELECT content FROM books WHERE id=?",byte[].class,bid),StandardCharsets.UTF_8));
    assertEquals(1,db.queryForObject("SELECT COUNT(*) FROM book_translations WHERE book_id=? AND lang='kk'",Integer.class,bid));
    catalog.save(admin,bid,input("Renamed test book"),null,null,null,null);
    assertEquals("Renamed test book",db.queryForObject("SELECT title FROM books WHERE id=?",String.class,bid));
    assertEquals("Original content",new String(db.queryForObject("SELECT content FROM books WHERE id=?",byte[].class,bid),StandardCharsets.UTF_8));
    catalog.save(admin,bid,input("Renamed test book"),txt("file","Updated content"),null,null,null);
    assertEquals("Updated content",new String(db.queryForObject("SELECT content FROM books WHERE id=?",byte[].class,bid),StandardCharsets.UTF_8));
  }
  @Test void archivingRestoringAndDeletingKeepHistory()throws Exception{
    Principal admin=account("test41_admin2","ADMIN"),reader=account("test41_reader2","READER");long bid=save(admin,"Archive test book");
    db.update("INSERT INTO reservations(user_id,book_id,pickup_day,due_day,status) VALUES(?,?,?,?,'ISSUED')",uid(reader),bid,java.sql.Date.valueOf(LocalDate.now()),java.sql.Date.valueOf(LocalDate.now().plusDays(7)));
    assertThrows(ResponseStatusException.class,()->catalog.changeState(admin,bid,new AdminCatalogController.BookState("delete")));
    db.update("UPDATE reservations SET status='RETURNED' WHERE book_id=?",bid);
    catalog.changeState(admin,bid,new AdminCatalogController.BookState("archive"));assertEquals(Boolean.FALSE,db.queryForObject("SELECT is_public FROM books WHERE id=?",Boolean.class,bid));
    catalog.changeState(admin,bid,new AdminCatalogController.BookState("restore"));assertEquals(Boolean.TRUE,db.queryForObject("SELECT is_public FROM books WHERE id=?",Boolean.class,bid));
    catalog.changeState(admin,bid,new AdminCatalogController.BookState("delete"));assertFalse(catalog.books(admin).stream().anyMatch(b->((Number)b.get("id")).longValue()==bid));
    assertEquals(1,db.queryForObject("SELECT COUNT(*) FROM reservations WHERE book_id=?",Integer.class,bid));
    assertTrue(catalog.logs(admin).stream().anyMatch(l->"DELETE_BOOK".equals(l.get("action"))&&"Archive test book".equals(l.get("target_name"))));
  }
  @Test void staffDeletionIsAdminOnlyAndDisablesAccount(){
    Principal admin=account("test41_admin3","ADMIN"),staff=account("test41_staff3","LIBRARIAN"),reader=account("test41_reader3","READER");long staffId=uid(staff);
    assertThrows(ResponseStatusException.class,()->catalog.deleteStaff(reader,staffId));assertThrows(ResponseStatusException.class,()->catalog.deleteStaff(admin,uid(reader)));
    catalog.deleteStaff(admin,staffId);assertEquals(Boolean.FALSE,db.queryForObject("SELECT active FROM app_users WHERE id=?",Boolean.class,staffId));assertNotNull(db.queryForObject("SELECT deleted_at FROM app_users WHERE id=?",java.sql.Timestamp.class,staffId));
  }
  @Test void readerMaySaveSeparatePredictionsForDifferentBooks()throws Exception{
    Principal admin=account("test41_admin4","ADMIN"),reader=account("test41_reader4","READER");long one=save(admin,"Capsule A"),two=save(admin,"Capsule B");
    passport.createCapsule(reader,one,new ReaderPassportController.Prediction("The main character will find the answer."));
    passport.createCapsule(reader,two,new ReaderPassportController.Prediction("The story will have a surprising ending."));
    assertEquals(2,db.queryForObject("SELECT COUNT(*) FROM reading_capsules WHERE user_id=?",Integer.class,uid(reader)));
  }
}
