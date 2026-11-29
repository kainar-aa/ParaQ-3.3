package kz.paraq;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.security.Principal;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

/** One playthrough = four decisions, at most three per reader per Almaty day. */
@RestController
@RequestMapping("/api/story")
public class StoryModeController {
  private final JdbcTemplate db;
  private final ObjectMapper json;
  private static final ZoneId TZ=ZoneId.of("Asia/Almaty");
  private static final Set<String> LANGS=Set.of("kk","ru","en");
  private static final Set<String> CHOICES=Set.of("peace","confront","leave","custom");
  private static final HttpClient HTTP=HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(6)).build();
  @Value("${STORY_AI_API_KEY:}") private String apiKey;
  @Value("${STORY_AI_MODEL:gpt-4.1-mini}") private String model;

  public StoryModeController(JdbcTemplate db,ObjectMapper json){this.db=db;this.json=json;}

  private ResponseStatusException fail(HttpStatus status,String msg){return new ResponseStatusException(status,msg);}
  private long viewer(Principal p){
    if(p==null)throw fail(HttpStatus.UNAUTHORIZED,"Login required");
    var users=db.queryForList("SELECT id FROM app_users WHERE username=? AND active=TRUE AND deleted_at IS NULL AND (banned_until IS NULL OR banned_until<CURRENT_TIMESTAMP)",p.getName());
    if(users.isEmpty())throw fail(HttpStatus.FORBIDDEN,"Account disabled");
    return ((Number)users.get(0).get("id")).longValue();
  }
  private long romeoBook(){
    var list=db.queryForList("SELECT id FROM books WHERE lower(title)=lower('Romeo and Juliet') AND is_public=TRUE ORDER BY id LIMIT 1");
    if(list.isEmpty())throw fail(HttpStatus.NOT_FOUND,"StoryMode book not found");
    return ((Number)list.get(0).get("id")).longValue();
  }
  private Map<String,Object> owned(long session,long user,boolean lock){
    var list=db.queryForList("SELECT * FROM story_sessions WHERE id=? AND user_id=?"+(lock?" FOR UPDATE":""),session,user);
    if(list.isEmpty())throw fail(HttpStatus.NOT_FOUND,"Story session not found");
    return list.get(0);
  }
  private String initial(String lang){return switch(lang){
    case "ru" -> "Верона. Действие III, сцена 1. Ты — Ромео. Тибальт ищет ссоры, Меркуцио не желает отступать. Ты недавно женился на Джульетте, но семьи всё ещё враждуют. Одно решение может изменить всё.";
    case "en" -> "Verona. Act III, Scene 1. You are Romeo. Tybalt wants a confrontation and Mercutio refuses to retreat. You have secretly married Juliet, but the families are still at war. Your next choice could change everything.";
    default -> "Верона. III акт, 1-көрініс. Сен — Ромеосың. Тибальт жанжал іздеп тұр, Меркуцио шегінгісі келмейді. Сен Джульеттаға жасырын үйлендің, бірақ екі отбасының жаулығы тоқтамады. Бір шешім бәрін өзгертуі мүмкін.";};}

  @GetMapping("/status") public Map<String,Object> status(Principal p){
    long uid=viewer(p);
    var start=LocalDate.now(TZ).atStartOfDay(TZ).toInstant();
    int used=db.queryForObject("SELECT COUNT(*) FROM story_sessions WHERE user_id=? AND created_at>=?",Integer.class,uid,Timestamp.from(start));
    var sessions=db.queryForList("SELECT id,book_id,lang,step,status,ending,created_at FROM story_sessions WHERE user_id=? ORDER BY id DESC LIMIT 10",uid);
    return Map.of("remaining",Math.max(0,3-used),"dailyLimit",3,"maxSteps",4,"aiAvailable",apiKey!=null&&!apiKey.isBlank(),"sessions",sessions);
  }
  public record Start(String lang){}
  @PostMapping("/start") @Transactional public Map<String,Object> start(Principal p,@RequestBody Start start){
    long uid=viewer(p);String lang=start==null?"kk":start.lang();
    if(lang==null||!LANGS.contains(lang))throw fail(HttpStatus.BAD_REQUEST,"Language must be kk, ru or en");
    // Lock the account row to serialize daily-limit checks from simultaneous requests.
    db.queryForList("SELECT id FROM app_users WHERE id=? FOR UPDATE",uid);
    var dayStart=LocalDate.now(TZ).atStartOfDay(TZ).toInstant();
    int used=db.queryForObject("SELECT COUNT(*) FROM story_sessions WHERE user_id=? AND created_at>=?",Integer.class,uid,Timestamp.from(dayStart));
    if(used>=3)throw fail(HttpStatus.TOO_MANY_REQUESTS,"Daily StoryMode limit reached (3)");
    var keys=new GeneratedKeyHolder();long book=romeoBook();
    db.update(c->{var st=c.prepareStatement("INSERT INTO story_sessions(user_id,book_id,lang,step,status,story_memory) VALUES(?,?,?,0,'ACTIVE',?)",java.sql.Statement.RETURN_GENERATED_KEYS);st.setLong(1,uid);st.setLong(2,book);st.setString(3,lang);st.setString(4,"Romeo secretly married Juliet. Tybalt and Mercutio are about to clash in Verona. Romeo must stay recognizable, and family hatred must remain central.");return st;},keys);
    long sid=((Number)keys.getKeys().get("id")).longValue();
    return detailFor(sid,uid);
  }
  @GetMapping("/{sessionId}") public Map<String,Object> get(Principal p,@PathVariable long sessionId){return detailFor(sessionId,viewer(p));}
  private Map<String,Object> detailFor(long sid,long uid){
    var s=owned(sid,uid,false);
    var chapters=db.queryForList("SELECT step,choice_label,scene,engine,created_at FROM story_chapters WHERE session_id=? ORDER BY step",sid);
    Map<String,Object> view=new LinkedHashMap<>();view.put("id",sid);view.put("lang",s.get("lang"));view.put("step",s.get("step"));view.put("status",s.get("status"));view.put("ending",s.get("ending"));view.put("initial",initial(String.valueOf(s.get("lang"))));view.put("chapters",chapters);
    view.put("scores",Map.of("peace",s.get("peace_score"),"risk",s.get("risk_score"),"trust",s.get("trust_score")));
    return view;
  }
  public record Choice(String choice,String custom){}
  @PostMapping("/{sessionId}/choice") @Transactional public Map<String,Object> choose(Principal p,@PathVariable long sessionId,@RequestBody Choice input){
    long uid=viewer(p);var s=owned(sessionId,uid,true);
    if(!"ACTIVE".equals(s.get("status")))throw fail(HttpStatus.CONFLICT,"Story already finished");
    if(input==null||!CHOICES.contains(input.choice()))throw fail(HttpStatus.BAD_REQUEST,"Invalid choice");
    String custom=input.custom()==null?"":input.custom().strip().replaceAll("[\\p{Cntrl}&&[^\\n\\t]]","");
    if("custom".equals(input.choice())&&(custom.length()<5||custom.length()>220))throw fail(HttpStatus.BAD_REQUEST,"Custom action must be 5–220 characters");
    int step=((Number)s.get("step")).intValue()+1;
    if(step>4)throw fail(HttpStatus.CONFLICT,"Maximum four choices");
    String label="custom".equals(input.choice())?custom:input.choice();
    int peace=((Number)s.get("peace_score")).intValue()+("peace".equals(input.choice())?2:0)+("leave".equals(input.choice())?1:0);
    int risk=((Number)s.get("risk_score")).intValue()+("confront".equals(input.choice())?2:0);
    int trust=((Number)s.get("trust_score")).intValue()+("leave".equals(input.choice())?2:0)+("peace".equals(input.choice())?1:0);
    String ending=null;
    if(step==4){ending=peace>=5&&risk<=2?"RECONCILIATION":risk>=5?"TRAGIC":"SEPARATION";}
    String lang=String.valueOf(s.get("lang"));
    String memory=String.valueOf(s.get("story_memory"));
    String scene=aiScene(lang,step,label,ending,memory);
    String engine=scene==null?"DEMO":"AI";
    if(scene==null)scene=demoScene(lang,step,label,ending,peace,risk,trust);
    db.update("INSERT INTO story_chapters(session_id,step,choice_label,scene,engine) VALUES(?,?,?,?,?)",sessionId,step,label,scene,engine);
    String updatedMemory=memory+"\nStep "+step+": "+label+". "+scene.substring(0,Math.min(450,scene.length())).replace('\n',' ');
    if(updatedMemory.length()>3400)updatedMemory=updatedMemory.substring(updatedMemory.length()-3400);
    db.update("UPDATE story_sessions SET step=?,peace_score=?,risk_score=?,trust_score=?,story_memory=?,ending=?,status=? WHERE id=?",step,peace,risk,trust,updatedMemory,ending,ending==null?"ACTIVE":"FINISHED",sessionId);
    return detailFor(sessionId,uid);
  }

  /** AI is optional; never disclose the API key to a browser, and fall back to deterministic demo. */
  private String aiScene(String lang,int step,String decision,String ending,String memory){
    if(apiKey==null||apiKey.isBlank())return null;
    try{
      String instructions="You write an educational alternate branch of Shakespeare's public-domain Romeo and Juliet. " +
        "The reader IS Romeo. Keep Verona, the Capulet/Montague feud, Romeo's compassionate temperament, Juliet, Mercutio and Tybalt consistent with prior events. " +
        "This starts at Act III Scene 1 after Romeo and Juliet secretly married. No modern objects, no contradictions. " +
        "Write about 180-240 words of ORIGINAL fictional prose, not Shakespeare quotations. The story MUST explore consequences of family hatred. " +
        "You are on decision "+step+" of four. Language: "+lang+". Previous memory: "+memory+". Romeo chooses: "+decision+". "+
        (ending==null?"Continue toward a consequential next decision. Do not conclude yet.":"Conclude NOW with ending type "+ending+". Keep the anti-feud central message, allow loss/consequences.");
      var request=Map.of("model",model,"max_completion_tokens",950,"messages",List.of(Map.of("role","user","content",instructions)));
      String body=json.writeValueAsString(request);
      var req=HttpRequest.newBuilder(URI.create("https://api.openai.com/v1/chat/completions"))
         .timeout(Duration.ofSeconds(20)).header("Authorization","Bearer "+apiKey).header("Content-Type","application/json")
         .POST(HttpRequest.BodyPublishers.ofString(body,StandardCharsets.UTF_8)).build();
      var result=HTTP.send(req,HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
      if(result.statusCode()!=200)return null;
      JsonNode root=json.readTree(result.body());String scene=root.path("choices").path(0).path("message").path("content").asText("").strip();
      return scene.length()>=160&&scene.length()<10000?scene:null;
    }catch(Exception e){System.out.println("[StoryMode] AI unavailable; using demo scene ("+e.getClass().getSimpleName()+")");return null;}
  }
  private String demoScene(String lang,int step,String choice,String ending,int peace,int risk,int trust){
    String action=switch(choice){case "peace"->lang.equals("ru")?"Ты попытался остановить ссору словами.":lang.equals("en")?"You tried to stop the argument with words.":"Сен жанжалды сөзбен тоқтатуға тырыстың.";
      case "confront"->lang.equals("ru")?"Ты выступил против Тибальта.":lang.equals("en")?"You confronted Tybalt.":"Сен Тибальтқа қарсы тұрдың.";
      case "leave"->lang.equals("ru")?"Ты попытался увести Меркуцио.":lang.equals("en")?"You tried to lead Mercutio away.":"Сен Меркуционы бұл жерден әкетуге тырыстың.";
      default -> (lang.equals("en")?"Your own action: ":lang.equals("ru")?"Твоё решение: ":"Сенің шешімің: ")+choice+".";};
    if(step==4){String result=switch(ending){case "TRAGIC"->lang.equals("ru")?"Вражда поглотила последние надежды. В финале семьи увидели, какой ценой обошлась их гордыня. Любовь не смогла отменить последствия насилия.":lang.equals("en")?"The feud swallowed their last hope. Both families finally saw the price of pride. Love alone could not undo the damage of violence.":"Жаулық соңғы үмітті жалмады. Екі отбасы да өз тәкаппарлығының құнын тым кеш түсінді. Махаббат зорлықтың салдарын жоя алмады.";
        case "RECONCILIATION"->lang.equals("ru")?"Ромео и Джульетта добились разговора между семьями. Примирение оказалось возможным, но дорого обошлось всем: память об утрате осталась с ними.":lang.equals("en")?"Romeo and Juliet brought their families to the same table. Peace became possible, but not without sacrifice; the cost of hatred remained with them.":"Ромео мен Джульетта екі отбасын сөйлестіре алды. Бейбітшілікке жол ашылды, бірақ оған жету үшін ауыр құрбандық жасалды.";
        default->lang.equals("ru")?"Ромео и Джульетта остались живы, но вынуждены были расстаться. Их разлука стала напоминанием о цене семейной ненависти.":lang.equals("en")?"Romeo and Juliet survived but could not remain together. Their separation exposed the true cost of their families' hatred.":"Ромео мен Джульетта тірі қалды, бірақ айырылысуға мәжбүр болды. Бұл айырылысу отбасылар жаулығының қаншалықты ауыр екенін көрсетті.";};return action+"\n\n"+result;}
    String development=switch(step){case 1->lang.equals("ru")?"Меркуцио удивился твоему выбору. Тибальт не отступил, но впервые замолчал на мгновение. На площади собрались свидетели, и теперь любое слово имеет значение.":lang.equals("en")?"Mercutio was startled by your decision. Tybalt did not retreat, yet the square fell quiet for a moment. Witnesses gathered; every word now mattered.":"Меркуцио сенің шешіміңе таңғалды. Тибальт шегінбесе де, алаң бір сәт үнсіз қалды. Айналаға адамдар жиналып, әр сөздің салмағы артты.";
      case 2->lang.equals("ru")?"Весть о столкновении достигла дома Капулетти. Джульетта ждёт объяснения. Ты должен решить, как защитить любимую, не предав друзей.":lang.equals("en")?"News of the confrontation reached the Capulet household. Juliet awaits an explanation. You must protect her without betraying your friends.":"Қақтығыс туралы хабар Капулетти үйіне жетті. Джульетта түсініктеме күтуде. Енді сүйгеніңді қорғап, достарыңның сенімін жоғалтпау жолын табуың керек.";
      default->lang.equals("ru")?"Отец Лоренцо предупреждает: каждый необдуманный шаг приблизит новую беду. Между двумя семьями ещё возможен разговор, но времени почти не осталось.":lang.equals("en")?"Friar Laurence warns that every reckless act risks another tragedy. There is still a chance for the families to speak, but time is running out.":"Лоренцо әкей әр асығыс қадам жаңа қайғыға әкелетінін ескертті. Отбасылардың тіл табысуына әлі мүмкіндік бар, бірақ уақыт азайып келеді.";};
    return action+"\n\n"+development+"\n\n"+(lang.equals("ru")?"Теперь выбор снова за тобой.":lang.equals("en")?"Now the next decision is yours.":"Келесі шешім тағы да сенің қолыңда.");
  }
}
