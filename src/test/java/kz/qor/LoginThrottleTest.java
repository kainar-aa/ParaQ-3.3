package kz.qor;

import static org.junit.jupiter.api.Assertions.*;

import java.time.*;
import org.junit.jupiter.api.Test;

class LoginThrottleTest {
  @Test
  void blocksSixthAttemptAndNormalizesKey() {
    var t = new LoginThrottle(Clock.systemUTC());
    for (int i = 0; i < 5; i++) assertTrue(t.allow("Tester"));
    assertFalse(t.allow(" tester "));
    assertTrue(t.allow("other"));
    t.success("TESTER");
    assertTrue(t.allow("tester"));
  }

  @Test
  void expiresWindow() {
    class Mutable extends Clock {
      long now;

      public ZoneId getZone() {
        return ZoneOffset.UTC;
      }

      public Clock withZone(ZoneId z) {
        return this;
      }

      public Instant instant() {
        return Instant.ofEpochMilli(now);
      }
    }
    var c = new Mutable();
    var t = new LoginThrottle(c);
    for (int i = 0; i < 5; i++) assertTrue(t.allow("tester"));
    assertFalse(t.allow("tester"));
    c.now = 300001;
    assertTrue(t.allow("tester"));
  }
}
