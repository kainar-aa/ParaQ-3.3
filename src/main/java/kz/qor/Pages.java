package kz.qor;

import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;

@Controller
class Pages {
  @GetMapping({"/manager", "/warehouse"})
  String workspace() {
    return "forward:/index.html";
  }
}
