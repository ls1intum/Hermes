package de.tum.cit.artemis.push;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/**
 * Answers a body that outgrew the limit while it was being read with 413. Jackson wraps the exception in an
 * {@code HttpMessageNotReadableException}; Spring matches handlers against the cause chain, so this still applies.
 */
@RestControllerAdvice
public class RequestBodyTooLargeAdvice {

    @ExceptionHandler(RequestBodyTooLargeException.class)
    public ResponseEntity<Void> handle() {
        return ResponseEntity.status(HttpStatus.CONTENT_TOO_LARGE).build();
    }
}
