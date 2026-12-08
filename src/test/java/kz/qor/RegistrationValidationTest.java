package kz.qor;

import static org.junit.jupiter.api.Assertions.*;

import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.web.server.ResponseStatusException;

class RegistrationValidationTest {
  @Test
  void acceptsSixCharactersAndPreservesPassword() {
    assertEquals(
        "aB3!xy",
        Api.registrationPassword(Map.of("password", "aB3!xy", "password_confirm", "aB3!xy")));
    assertEquals(" abcde ", Api.password(Map.of("password", " abcde ")));
  }

  @Test
  void rejectsShortBlankAndOversizedPasswords() {
    for (String p : new String[] {"abcde", "      ", "я".repeat(37)}) {
      assertEquals(
          "passwordInvalid",
          assertThrows(ResponseStatusException.class, () -> Api.password(Map.of("password", p)))
              .getReason());
    }
  }

  @Test
  void requiresMatchingConfirmation() {
    assertEquals(
        "passwordMismatch",
        assertThrows(
                ResponseStatusException.class,
                () ->
                    Api.registrationPassword(
                        Map.of("password", "abcdef", "password_confirm", "abcdeg")))
            .getReason());
    assertThrows(
        ResponseStatusException.class,
        () -> Api.registrationPassword(Map.of("password", "abcdef")));
  }

  @Test
  void normalizesUsernameAndRejectsInvalidInput() {
    assertEquals("tester_01", Api.username(Map.of("username", " Tester_01 ")));
    for (String u : new String[] {"ab", "   ", "foo bar", "test/abc"}) {
      assertThrows(ResponseStatusException.class, () -> Api.username(Map.of("username", u)));
    }
  }

  @Test
  void bcryptRoundTrip() {
    var encoder = new BCryptPasswordEncoder();
    String raw =
        Api.registrationPassword(Map.of("password", "aB3!xy", "password_confirm", "aB3!xy"));
    String hash = encoder.encode(raw);
    assertNotEquals(raw, hash);
    assertTrue(encoder.matches(raw, hash));
    assertFalse(encoder.matches("wrong!", hash));
  }
}
