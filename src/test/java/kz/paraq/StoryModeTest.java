package kz.paraq;

import java.security.Principal;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest(properties={
  "spring.datasource.url=jdbc:h2:mem:storyModeTest;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1",
  "spring.sql.init.mode=always","PARAQ_ADMIN_USERNAME=","PARAQ_ADMIN_PASSWORD=","STORY_AI_API_KEY="
})
class StoryModeTest {
  @Autowired JdbcTemplate db;
  @Autowired StoryModeController story;
  private Principal reader(String login){
    db.update("INSERT INTO app_users(username,full_name,password_hash,role) VALUES(?,?,?,'READER')",login,login,"test-hash");
    return ()->login;
  }
  @Test @Transactional void fourPeaceChoicesProduceReconciliationAndPersist(){
    Principal p=reader("story_peace_01");
    var start=story.start(p,new StoryModeController.Start("kk"));
    long sid=((Number)start.get("id")).longValue();
    for(int n=0;n<4;n++){story.choose(p,sid,new StoryModeController.Choice("peace",null));}
    var result=story.get(p,sid);
    assertEquals("FINISHED",result.get("status"));
    assertEquals("RECONCILIATION",result.get("ending"));
    assertEquals(4,((Number)result.get("step")).intValue());
    assertEquals(4,((java.util.List<?>)result.get("chapters")).size());
    assertThrows(ResponseStatusException.class,()->story.choose(p,sid,new StoryModeController.Choice("peace",null)));
  }
  @Test @Transactional void riskyChoicesProduceTragedyAndArePrivate(){
    Principal p=reader("story_risk_02"),other=reader("story_other_03");
    long sid=((Number)story.start(p,new StoryModeController.Start("en")).get("id")).longValue();
    assertThrows(ResponseStatusException.class,()->story.get(other,sid));
    for(int n=0;n<4;n++)story.choose(p,sid,new StoryModeController.Choice("confront",null));
    assertEquals("TRAGIC",story.get(p,sid).get("ending"));
  }
  @Test @Transactional void dailyLimitAndInputValidation(){
    Principal p=reader("story_limit_04");
    assertThrows(ResponseStatusException.class,()->story.start(p,new StoryModeController.Start("zz")));
    long sid=((Number)story.start(p,new StoryModeController.Start("ru")).get("id")).longValue();
    assertThrows(ResponseStatusException.class,()->story.choose(p,sid,new StoryModeController.Choice("custom","a")));
    story.start(p,new StoryModeController.Start("ru"));story.start(p,new StoryModeController.Start("ru"));
    assertEquals(0,story.status(p).get("remaining"));
    assertThrows(ResponseStatusException.class,()->story.start(p,new StoryModeController.Start("ru")));
  }
}
