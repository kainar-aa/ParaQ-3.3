package kz.qor;

import java.time.Clock;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

/** Bounded, process-local login-attempt limiter. Reset on successful login. */
final class LoginThrottle {
  private final long window;
  private static final int MAX_KEYS = 10000;
  private final int allowed;
  private final Clock clock;
  private final Map<String, Attempt> attempts = new HashMap<>();

  private record Attempt(int count, long expires) {}

  LoginThrottle(Clock clock) {
    this(clock, 5, 300000);
  }

  LoginThrottle(Clock clock, int allowed, long window) {
    this.clock = clock;
    this.allowed = allowed;
    this.window = window;
  }

  private String key(String username) {
    String s = username == null ? "" : username.trim().toLowerCase(Locale.ROOT);
    return s.matches("[a-z0-9_.:-]{1,80}") ? s : "<invalid>";
  }

  synchronized boolean allow(String username) {
    long now = clock.millis();
    String key = key(username);
    Attempt a = attempts.get(key);
    if (a == null || a.expires() <= now) {
      if (attempts.size() >= MAX_KEYS) {
        attempts.entrySet().removeIf(e -> e.getValue().expires() <= now);
        if (attempts.size() >= MAX_KEYS) return false;
      }
      attempts.put(key, new Attempt(1, now + window));
      return true;
    }
    if (a.count() >= allowed) return false;
    attempts.put(key, new Attempt(a.count() + 1, a.expires()));
    return true;
  }

  synchronized void success(String username) {
    attempts.remove(key(username));
  }
}
