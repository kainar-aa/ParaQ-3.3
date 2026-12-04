package kz.paraq;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.Principal;
import java.util.*;
import org.springframework.http.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

/** Administrative catalog changes, with an atomic metadata/file update and historical records preserved. */
@RestController
@RequestMapping("/api/admin/manage")
public class AdminCatalogController {
  private final JdbcTemplate db;
  private final PasswordEncoder encoder;
  public AdminCatalogController(JdbcTemplate db,PasswordEncoder encoder){this.db=db;this.encoder=encoder;}
  private static void need(boolean ok,HttpStatus code,String message){if(!ok)throw new ResponseStatusException(code,message);}
  private static long id(Object value){return ((Number)value).longValue();}
  private long admin(Principal p){
    need(p!=null,HttpStatus.UNAUTHORIZED,"Login required");
    var rows=db.queryForList("SELECT id FROM app_users WHERE username=? AND role='ADMIN' AND active=TRUE AND deleted_at IS NULL AND (banned_until IS NULL OR banned_until<CURRENT_TIMESTAMP)",p.getName());
    need(!rows.isEmpty(),HttpStatus.FORBIDDEN,"Admin only");return id(rows.getFirst().get("id"));
  }
  private Map<String,Object> lockBook(long bid){
    var rows=db.queryForList("SELECT id,title,is_public,portal_deleted_at FROM books WHERE id=? FOR UPDATE",bid);
    need(!rows.isEmpty()&&rows.getFirst().get("portal_deleted_at")==null,HttpStatus.NOT_FOUND,"Book not found");return rows.getFirst();
  }
  private int count(String sql,Object... args){return db.queryForObject(sql,Integer.class,args);}
  private int activeLoans(long bid){return count("SELECT COUNT(*) FROM reservations WHERE book_id=? AND status IN ('RESERVED','READY','ISSUED')",bid);}
  private void audit(long actor,String action,String kind,long target,String detail){db.update("INSERT INTO audit_log(actor_id,action,subject_type,subject_id,detail) VALUES(?,?,?,?,?)",actor,action,kind,target,detail);}
  @GetMapping("/books") public List<Map<String,Object>> books(Principal p){
    admin(p);return db.queryForList("""
      SELECT b.id,b.title,b.title_kk,b.title_ru,b.title_en,b.author,b.genre,b.language,b.description,b.cover_url,b.copies,b.is_public,b.content_type,
       CASE WHEN b.content IS NOT NULL THEN TRUE ELSE FALSE END AS has_file,
       EXISTS(SELECT 1 FROM book_translations t WHERE t.book_id=b.id AND t.lang='kk') AS has_kk,
       EXISTS(SELECT 1 FROM book_translations t WHERE t.book_id=b.id AND t.lang='ru') AS has_ru,
       EXISTS(SELECT 1 FROM book_translations t WHERE t.book_id=b.id AND t.lang='en') AS has_en,
       (SELECT COUNT(*) FROM reservations r WHERE r.book_id=b.id AND r.status IN ('RESERVED','READY','ISSUED')) AS active_loans
      FROM books b WHERE b.portal_deleted_at IS NULL ORDER BY b.id DESC
      """);
  }
  public record BookInput(String title,String titleKk,String titleRu,String titleEn,String author,String genre,String language,String description,String coverUrl,Integer copies,Boolean isPublic){}
  private String text(String s,int max){String v=s==null?"":s.trim();need(v.length()<=max,HttpStatus.BAD_REQUEST,"Text too long");return v;}
  private record FileData(byte[] bytes,String mime){}
  private FileData parseFile(MultipartFile file,boolean translation)throws IOException{
    if(file==null||file.isEmpty())return null;
    need(file.getSize()<=(translation?4_000_000:10_000_000),HttpStatus.BAD_REQUEST,"File too large");
    String name=Objects.toString(file.getOriginalFilename(),"").toLowerCase(Locale.ROOT);byte[] data=file.getBytes();String mime;
    if(name.endsWith(".txt")){
      try{String decoded=StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(data)).toString();need(!decoded.isBlank(),HttpStatus.BAD_REQUEST,"Empty text file");}
      catch(java.nio.charset.CharacterCodingException e){throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"TXT must use UTF-8");}
      mime="text/plain";
    }else if(!translation&&name.endsWith(".pdf")&&data.length>4&&new String(data,0,4,StandardCharsets.US_ASCII).equals("%PDF"))mime="application/pdf";
    else if(!translation&&name.endsWith(".epub")&&data.length>2&&data[0]=='P'&&data[1]=='K')mime="application/epub+zip";
    else throw new ResponseStatusException(HttpStatus.BAD_REQUEST,translation?"Translation must be TXT":"Allowed: TXT, PDF, EPUB");
    return new FileData(data,mime);
  }
  @PostMapping(value="/books/save",consumes=MediaType.MULTIPART_FORM_DATA_VALUE) @Transactional(rollbackFor=IOException.class)
  public Map<String,Object> save(Principal p,@RequestParam(defaultValue="0") long bookId,@RequestPart("metadata") BookInput x,
      @RequestPart(value="file",required=false) MultipartFile file,@RequestPart(value="kkFile",required=false) MultipartFile kkFile,
      @RequestPart(value="ruFile",required=false) MultipartFile ruFile,@RequestPart(value="enFile",required=false) MultipartFile enFile)throws IOException{
    long actor=admin(p);need(x!=null,HttpStatus.BAD_REQUEST,"Book information required");
    String title=text(x.title(),220),author=text(x.author(),180),kk=text(x.titleKk(),220),ru=text(x.titleRu(),220),en=text(x.titleEn(),220),genre=text(x.genre(),80),lang=text(x.language(),6),desc=text(x.description(),4000),cover=text(x.coverUrl(),800);
    need(!title.isBlank()&&!author.isBlank(),HttpStatus.BAD_REQUEST,"Title and author required");
    need(x.copies()!=null&&x.copies()>=0&&x.copies()<=100000,HttpStatus.BAD_REQUEST,"Invalid copies");
    need(Set.of("kk","ru","en").contains(lang),HttpStatus.BAD_REQUEST,"Invalid language");
    need(cover.isEmpty()||cover.startsWith("https://"),HttpStatus.BAD_REQUEST,"Cover must use HTTPS");
    boolean published=!Boolean.FALSE.equals(x.isPublic());
    FileData main=parseFile(file,false),k=parseFile(kkFile,true),r=parseFile(ruFile,true),e=parseFile(enFile,true);
    long bid=bookId;
    if(bid==0){
      var key=new org.springframework.jdbc.support.GeneratedKeyHolder();
      db.update(c->{var ps=c.prepareStatement("INSERT INTO books(title,title_kk,title_ru,title_en,author,genre,language,description,cover_url,copies,is_public) VALUES(?,?,?,?,?,?,?,?,?,?,?)",new String[]{"id"});Object[] vals={title,kk,ru,en,author,genre,lang,desc,cover,x.copies(),published};for(int i=0;i<vals.length;i++)ps.setObject(i+1,vals[i]);return ps;},key);
      bid=Objects.requireNonNull(key.getKey()).longValue();audit(actor,"ADD_BOOK","BOOK",bid,title);
    }else{
      lockBook(bid);int loans=activeLoans(bid);need(x.copies()>=loans,HttpStatus.CONFLICT,"Copies cannot be fewer than active loans");
      need(published||loans==0,HttpStatus.CONFLICT,"Return active loans before archiving");
      db.update("UPDATE books SET title=?,title_kk=?,title_ru=?,title_en=?,author=?,genre=?,language=?,description=?,cover_url=?,copies=?,is_public=? WHERE id=?",title,kk,ru,en,author,genre,lang,desc,cover,x.copies(),published,bid);
      audit(actor,"EDIT_BOOK","BOOK",bid,title);
    }
    if(main!=null){db.update("UPDATE books SET content=?,content_type=? WHERE id=?",main.bytes(),main.mime(),bid);audit(actor,"UPLOAD_EBOOK","BOOK",bid,main.mime()+" bytes="+main.bytes().length);}
    saveTranslation(actor,bid,"kk",k);saveTranslation(actor,bid,"ru",r);saveTranslation(actor,bid,"en",e);
    if(!published)db.update("UPDATE waitlist SET status='CANCELLED' WHERE book_id=? AND status='WAITING'",bid);
    return Map.of("ok",true,"id",bid);
  }
  private void saveTranslation(long actor,long bid,String lang,FileData data){if(data==null)return;
    db.update("DELETE FROM book_translations WHERE book_id=? AND lang=?",bid,lang);
    db.update("INSERT INTO book_translations(book_id,lang,content,source_label) VALUES(?,?,?,?)",bid,lang,data.bytes(),"Uploaded by administrator");
    audit(actor,"UPLOAD_TRANSLATION","BOOK",bid,lang);
  }
  public record BookState(String action){}
  @PostMapping("/books/{bid}/state") @Transactional public Map<String,Object> changeState(Principal p,@PathVariable long bid,@RequestBody BookState x){
    long actor=admin(p);var book=lockBook(bid);String action=x==null?"":Objects.toString(x.action(),"");
    need(Set.of("archive","restore","delete").contains(action),HttpStatus.BAD_REQUEST,"Invalid action");
    if(!"restore".equals(action)){
      need(activeLoans(bid)==0,HttpStatus.CONFLICT,"Return active loans before archiving or deleting");
      db.update("UPDATE waitlist SET status='CANCELLED' WHERE book_id=? AND status='WAITING'",bid);
    }
    if("delete".equals(action))db.update("UPDATE books SET is_public=FALSE,portal_deleted_at=CURRENT_TIMESTAMP WHERE id=?",bid);
    else db.update("UPDATE books SET is_public=? WHERE id=?","restore".equals(action),bid);
    audit(actor,switch(action){case "delete"->"DELETE_BOOK";case "restore"->"RESTORE_BOOK";default->"ARCHIVE_BOOK";},"BOOK",bid,Objects.toString(book.get("title"),""));
    return Map.of("ok",true);
  }
  @DeleteMapping("/staff/{uid}") @Transactional public Map<String,Object> deleteStaff(Principal p,@PathVariable long uid){
    long actor=admin(p);var rows=db.queryForList("SELECT role,deleted_at FROM app_users WHERE id=? FOR UPDATE",uid);
    need(!rows.isEmpty()&&"LIBRARIAN".equals(rows.getFirst().get("role"))&&rows.getFirst().get("deleted_at")==null,HttpStatus.NOT_FOUND,"Librarian not found");
    need(count("SELECT COUNT(*) FROM reservations WHERE user_id=? AND status IN ('RESERVED','READY','ISSUED')",uid)==0,HttpStatus.CONFLICT,"Account has active loans");
    db.update("UPDATE app_users SET active=FALSE,deleted_at=CURRENT_TIMESTAMP,banned_until=NULL,username=?,full_name='Deleted librarian',email=NULL,phone=NULL,address=NULL,password_hash=? WHERE id=?","deleted_staff_"+UUID.randomUUID().toString().replace("-","").substring(0,20),encoder.encode(UUID.randomUUID().toString()),uid);
    audit(actor,"DELETE_STAFF","USER",uid,"Librarian account disabled; history preserved");return Map.of("ok",true);
  }
  @GetMapping("/logs") public List<Map<String,Object>> logs(Principal p){
    admin(p);return db.queryForList("""
      SELECT l.id,l.created_at,l.action,l.subject_type,l.subject_id,l.detail,u.username AS actor,
        CASE WHEN l.subject_type='USER' THEN tu.full_name WHEN l.subject_type='BOOK' THEN b.title
         WHEN l.subject_type='RESERVATION' THEN rb.title ELSE NULL END AS target_name,
        ru.full_name AS reader_name
      FROM audit_log l LEFT JOIN app_users u ON u.id=l.actor_id
       LEFT JOIN app_users tu ON l.subject_type='USER' AND tu.id=l.subject_id
       LEFT JOIN books b ON l.subject_type='BOOK' AND b.id=l.subject_id
       LEFT JOIN reservations r ON l.subject_type='RESERVATION' AND r.id=l.subject_id
       LEFT JOIN books rb ON rb.id=r.book_id LEFT JOIN app_users ru ON ru.id=r.user_id
      ORDER BY l.id DESC LIMIT 200
      """);
  }
}
