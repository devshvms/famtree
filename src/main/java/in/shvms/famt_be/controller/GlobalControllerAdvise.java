package in.shvms.famt_be.controller;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.AuthenticationException;
import org.springframework.web.bind.annotation.ControllerAdvice;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;

import java.util.Map;

/**
 * Last-resort exception mapping.
 *
 * <p>The catch-all used to be the only security-relevant handler here, and it
 * answered 500 for everything it caught - {@link AccessDeniedException}
 * included. So every denial that {@code @PreAuthorize} produced surfaced as
 * "Internal Server Error": callers could not tell a refusal from a crash, and a
 * genuine fault looked identical to a working permission check. The security
 * exceptions are mapped explicitly, ahead of the catch-all.
 *
 * <p>The catch-all also echoed {@code ex.getMessage()} straight to the client,
 * which leaks internals on an unexpected fault. It now returns a fixed string.
 *
 * <p>Extending {@link ResponseEntityExceptionHandler} hands Spring MVC's own
 * exceptions back to Spring, which knows their correct statuses. Without it the
 * catch-all claimed those too, so an unrouted URL answered 500 instead of 404,
 * a wrong method 500 instead of 405, and malformed JSON 500 instead of 400 -
 * every client mistake looked like a server fault.
 */
@ControllerAdvice
public class GlobalControllerAdvise extends ResponseEntityExceptionHandler {

    /** A role check or another authorization rule said no. */
    @ExceptionHandler(AccessDeniedException.class)
    public ResponseEntity<Map<String, String>> handleAccessDenied(AccessDeniedException ex) {
        return ResponseEntity.status(HttpStatus.FORBIDDEN)
                .body(Map.of("error", "Access denied"));
    }

    /** No usable credentials were presented. */
    @ExceptionHandler(AuthenticationException.class)
    public ResponseEntity<Map<String, String>> handleAuthentication(AuthenticationException ex) {
        return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                .body(Map.of("error", "Authentication required"));
    }

    /** Controllers raise this for a cross-tenant attempt. */
    @ExceptionHandler(SecurityException.class)
    public ResponseEntity<Map<String, String>> handleSecurity(SecurityException ex) {
        return ResponseEntity.status(HttpStatus.FORBIDDEN)
                .body(Map.of("error", ex.getMessage()));
    }

    @ExceptionHandler(IllegalArgumentException.class)
    public ResponseEntity<Map<String, String>> handleIllegalArgument(IllegalArgumentException ex) {
        return ResponseEntity.badRequest().body(Map.of("error", ex.getMessage()));
    }

    @ExceptionHandler(IllegalStateException.class)
    public ResponseEntity<Map<String, String>> handleIllegalState(IllegalStateException ex) {
        return ResponseEntity.badRequest().body(Map.of("error", ex.getMessage()));
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<Map<String, String>> handleException(Exception ex) {
        return ResponseEntity.internalServerError()
                .body(Map.of("error", "An unexpected error occurred"));
    }
}
