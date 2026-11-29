package kz.paraq;

import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.security.Principal;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

/** Independent language versions, without altering an existing book's file or history. */
@RestController
@RequestMapping("/api/book-languages")
public class BookTranslationsController {
  private final JdbcTemplate db;
  private static final Set<String> LANGS=Set.of("kk","ru","en");
  private static final HttpClient CLIENT=HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(7)).followRedirects(HttpClient.Redirect.NORMAL).build();
  BookTranslationsController(JdbcTemplate db){this.db=db;}
  private void validateLang(String lang){if(!LANGS.contains(lang))throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Unsupported language");}
  private void requireAdmin(Principal p){
    if(p==null)throw new ResponseStatusException(HttpStatus.UNAUTHORIZED,"Login required");
    if(db.queryForList("SELECT id FROM app_users WHERE username=? AND role='ADMIN' AND active=TRUE AND deleted_at IS NULL AND (banned_until IS NULL OR banned_until < CURRENT_TIMESTAMP)",p.getName()).isEmpty())
      throw new ResponseStatusException(HttpStatus.FORBIDDEN,"Admin required");
  }
  private void bookExists(long bookId){
    if(db.queryForList("SELECT id FROM books WHERE id=? AND is_public=TRUE",bookId).isEmpty())throw new ResponseStatusException(HttpStatus.NOT_FOUND,"Book not found");
  }
  private void isRomeo(long bookId){
    if(db.queryForList("SELECT id FROM books WHERE id=? AND lower(title)='romeo and juliet'",bookId).isEmpty())throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Only Romeo and Juliet may use automatic import");
  }
  @GetMapping("/{id}") public List<Map<String,Object>> languages(@PathVariable long id){
    bookExists(id);return db.queryForList("SELECT lang,source_label,LENGTH(content) AS bytes FROM book_translations WHERE book_id=? ORDER BY lang",id);
  }
  @GetMapping(value="/{id}/{lang}",produces="text/plain;charset=UTF-8")
  public ResponseEntity<byte[]> read(Principal p,@PathVariable long id,@PathVariable String lang){
    if(p==null)throw new ResponseStatusException(HttpStatus.UNAUTHORIZED,"Login required");
    validateLang(lang);bookExists(id);
    var l=db.queryForList("SELECT content FROM book_translations WHERE book_id=? AND lang=?",id,lang);
    if(l.isEmpty())throw new ResponseStatusException(HttpStatus.NOT_FOUND,"This language is not uploaded yet");
    return ResponseEntity.ok().contentType(new MediaType("text","plain",StandardCharsets.UTF_8)).body((byte[])l.get(0).get("content"));
  }
  @PostMapping(value="/{id}/{lang}",consumes=MediaType.MULTIPART_FORM_DATA_VALUE) @Transactional
  public Map<String,Object> upload(Principal p,@PathVariable long id,@PathVariable String lang,@RequestPart("file") MultipartFile file)throws IOException{
    requireAdmin(p);bookExists(id);validateLang(lang);
    if(file.isEmpty()||file.getSize()>4_000_000||!String.valueOf(file.getOriginalFilename()).toLowerCase().endsWith(".txt"))
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Provide a TXT file, max 4 MB");
    byte[] bytes=file.getBytes();String content=new String(bytes,StandardCharsets.UTF_8);
    if(content.length()<5000||content.contains("\ufffd"))throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Expected full-length, valid UTF-8 text");
    save(id,lang,content,"Uploaded by administrator");return Map.of("ok",true,"characters",content.length());
  }
  @PostMapping("/{id}/{lang}/import") @Transactional
  public Map<String,Object> importPublicDomain(Principal p,@PathVariable long id,@PathVariable String lang)throws Exception{
    requireAdmin(p);bookExists(id);isRomeo(id);
    if(!Set.of("en","ru").contains(lang))throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Automatic import is supported for en and ru only");
    String url;
    if(lang.equals("en"))url="https://www.gutenberg.org/cache/epub/1513/pg1513.txt";
    else {
      String title="Ромео_и_Джульетта_(Шекспир;_Михаловский)/2001";
      url="https://ru.wikisource.org/w/index.php?title="+URLEncoder.encode(title,StandardCharsets.UTF_8)+"&action=raw";
    }
    // URL is a fixed allowlist, never caller-provided (no SSRF).
    var request=HttpRequest.newBuilder(URI.create(url)).GET().timeout(Duration.ofSeconds(18)).header("User-Agent","ParaQ-Educational-Demo/1.0 (public-domain book import)").build();
    HttpResponse<String> r;
    try{r=CLIENT.send(request,HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));}
    catch(Exception e){throw new ResponseStatusException(HttpStatus.BAD_GATEWAY,"Source unavailable, upload a TXT file instead");}
    if(r.statusCode()!=200)throw new ResponseStatusException(HttpStatus.BAD_GATEWAY,"Source returned HTTP "+r.statusCode());
    String content=r.body();
    if(lang.equals("en")){
      int from=content.indexOf("*** START OF THE PROJECT GUTENBERG EBOOK");
      int until=content.indexOf("*** END OF THE PROJECT GUTENBERG EBOOK");
      if(from>=0){int endLine=content.indexOf('\n',from);if(endLine>0)content=content.substring(endLine+1,until>endLine?until:content.length());}
    }else{
      // Wikisource wikitext contains a complete PD translation plus wiki templates.
      content=content.replaceAll("(?s)<!--.*?-->","");
      content=content.replaceAll("(?m)^\\{\\{[^\\n]*\\}\\}\\s*$","");
      content=content.replaceAll("(?m)^\\[\\[Категория:[^\\n]*$","");
      content=content.replaceAll("\\[\\[([^]\\|]+)\\|([^]]+)\\]\\]","$2");
      content=content.replaceAll("\\[\\[([^]]+)\\]\\]","$1");
      content=content.replaceAll("(?m)^={2,}\\s*(.*?)\\s*={2,}\\s*$","$1");
      content=content.replaceAll("<[^>]{1,100}>","");
      content=content.replace("'''","").replace("''","");
    }
    if(content.length()<60000||content.length()>2_500_000)
      throw new ResponseStatusException(HttpStatus.BAD_GATEWAY,"Imported text is incomplete; use a verified TXT upload");
    save(id,lang,content,lang.equals("en")?"Project Gutenberg #1513 (public domain)":"Wikisource / D. Mikhalovsky (public domain)");
    return Map.of("ok",true,"characters",content.length());
  }
  private void save(long book,String lang,String content,String source){
    db.update("DELETE FROM book_translations WHERE book_id=? AND lang=?",book,lang);
    db.update("INSERT INTO book_translations(book_id,lang,content,source_label) VALUES(?,?,?,?)",book,lang,content.getBytes(StandardCharsets.UTF_8),source);
  }
}
