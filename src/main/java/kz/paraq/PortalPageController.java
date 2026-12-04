package kz.paraq;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import org.springframework.core.io.ClassPathResource;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;

/** Distinct URLs share the existing application shell and its authenticated APIs. */
@RestController
public class PortalPageController {
  @GetMapping(value={"/","/index.html","/admin","/admin/","/librarian","/librarian/","/contact","/contact/"},produces="text/html;charset=UTF-8")
  public ResponseEntity<String> page() throws IOException {
    String html=new ClassPathResource("static/index.html").getContentAsString(StandardCharsets.UTF_8);
    html=html.replace("</head>","<link rel=\"stylesheet\" href=\"/portal.css?v=4.2.0\" /></head>")
      .replace("</body>","<script defer src=\"/portal.js?v=4.2.0\"></script></body>");
    return ResponseEntity.ok().cacheControl(CacheControl.noStore()).contentType(new MediaType("text","html",StandardCharsets.UTF_8)).body(html);
  }
}
