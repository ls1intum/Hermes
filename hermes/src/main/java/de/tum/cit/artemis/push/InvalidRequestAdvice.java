package de.tum.cit.artemis.push;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.validation.FieldError;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import java.util.List;

/**
 * Answers a request that fails validation with 400 and logs only the names of the offending fields.
 *
 * <p>Spring's default handler logs the whole exception message, which contains every rejected value. The relay is
 * reachable without authentication, so that would write device tokens (sensitive) to the log and let anyone turn
 * each rejected request, up to the body limit in size, into a log flood.
 */
@RestControllerAdvice
public class InvalidRequestAdvice {

    private static final Logger log = LoggerFactory.getLogger(InvalidRequestAdvice.class);

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<Void> handle(MethodArgumentNotValidException exception) {
        List<String> fields = exception.getBindingResult().getAllErrors().stream()
                .map(error -> error instanceof FieldError fieldError ? fieldError.getField() : error.getObjectName())
                .distinct()
                .toList();
        log.warn("Rejected a request with invalid field(s): {}", fields);
        return ResponseEntity.status(HttpStatus.BAD_REQUEST).build();
    }
}
