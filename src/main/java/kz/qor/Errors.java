package kz.qor;

import java.util.Map;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestControllerAdvice
class Errors {
  @ExceptionHandler(ResponseStatusException.class)
  ResponseEntity<?> status(ResponseStatusException e) {
    return ResponseEntity.status(e.getStatusCode())
        .body(Map.of("error", java.util.Objects.toString(e.getReason(), "invalid")));
  }

  @ExceptionHandler({
    IllegalArgumentException.class,
    org.springframework.http.converter.HttpMessageNotReadableException.class
  })
  ResponseEntity<?> input() {
    return ResponseEntity.badRequest().body(Map.of("error", "invalid"));
  }

  @ExceptionHandler(org.springframework.dao.DataAccessException.class)
  ResponseEntity<?> conflict(org.springframework.dao.DataAccessException e) {
    return ResponseEntity.status(
            e instanceof org.springframework.jdbc.CannotGetJdbcConnectionException ? 503 : 409)
        .body(Map.of("error", "operationRejected"));
  }
}
