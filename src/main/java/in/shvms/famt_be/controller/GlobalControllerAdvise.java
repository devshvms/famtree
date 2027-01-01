package in.shvms.famt_be.controller;

import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.web.ErrorResponse;
import org.springframework.web.bind.annotation.ControllerAdvice;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

import java.util.Map;

/**
 * Fallback for anything a controller did not map itself. Every error has the
 * same {@code {"error": "..."}} body, so clients need only one way to read it.
 */
@ControllerAdvice
@Slf4j
public class GlobalControllerAdvise {

    private static ResponseEntity<Map<String, String>> error(HttpStatus status, String message) {
        return ResponseEntity.status(status).body(Map.of("error", message));
    }

    /** Thrown by @PreAuthorize. Without this the generic handler reports it as a 500. */
    @ExceptionHandler({AccessDeniedException.class, SecurityException.class})
    public ResponseEntity<Map<String, String>> handleAccessDenied(Exception ex) {
        return error(HttpStatus.FORBIDDEN, "You do not have permission to do this");
    }

    @ExceptionHandler(IllegalArgumentException.class)
    public ResponseEntity<Map<String, String>> handleIllegalArgument(IllegalArgumentException ex) {
        return error(HttpStatus.BAD_REQUEST, String.valueOf(ex.getMessage()));
    }

    @ExceptionHandler({HttpMessageNotReadableException.class, MethodArgumentTypeMismatchException.class})
    public ResponseEntity<Map<String, String>> handleUnreadable(Exception ex) {
        return error(HttpStatus.BAD_REQUEST, "The request could not be read. Check the field values.");
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<Map<String, String>> handleException(Exception ex) {
        // Spring's own web exceptions (404, 405, missing parameter) know their status
        if (ex instanceof ErrorResponse response) {
            String detail = response.getBody().getDetail();
            return ResponseEntity.status(response.getStatusCode())
                    .body(Map.of("error", detail != null ? detail : "Request failed"));
        }
        log.error("Unhandled error", ex);
        return error(HttpStatus.INTERNAL_SERVER_ERROR, "Something went wrong. Please try again.");
    }
}
