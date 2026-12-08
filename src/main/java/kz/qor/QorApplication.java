package kz.qor;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

@org.springframework.scheduling.annotation.EnableScheduling
@SpringBootApplication
public class QorApplication {
  public static void main(String[] args) {
    SpringApplication.run(QorApplication.class, args);
  }
}
