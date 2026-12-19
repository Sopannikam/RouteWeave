package weave;

import java.time.Instant;
import java.util.*;
import jakarta.validation.ConstraintViolationException;
import org.slf4j.MDC;
import org.springframework.dao.*;
import org.springframework.http.*;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.method.annotation.HandlerMethodValidationException;
import org.springframework.web.server.ResponseStatusException;
import weave.booking.BookingService;

@RestControllerAdvice
public class ApiErrors {
    public record ErrorBody(String code, String message, Instant timestamp, String correlationId) {}

    private ResponseEntity<ErrorBody> error(HttpStatusCode status, String code, String message) {
        return ResponseEntity.status(status).body(new ErrorBody(code,message,Instant.now(),MDC.get("correlationId")));
    }

    @ExceptionHandler(IllegalArgumentException.class)
    ResponseEntity<ErrorBody> invalid(RuntimeException e) {
        return error(HttpStatus.BAD_REQUEST,"INVALID_REQUEST",e.getMessage());
    }

    @ExceptionHandler({MethodArgumentNotValidException.class, HandlerMethodValidationException.class,
            ConstraintViolationException.class,HttpMessageNotReadableException.class})
    ResponseEntity<ErrorBody> validation(Exception e) {
        return error(HttpStatus.BAD_REQUEST,"VALIDATION_FAILED","Check the request fields and try again");
    }

    @ExceptionHandler(BookingService.Conflict.class)
    ResponseEntity<ErrorBody> conflict(BookingService.Conflict e) {
        return error(HttpStatus.CONFLICT,"BOOKING_CONFLICT",e.getMessage());
    }

    @ExceptionHandler(DataIntegrityViolationException.class)
    ResponseEntity<ErrorBody> integrity() {
        return error(HttpStatus.CONFLICT,"DATA_CONFLICT","Conflicting request; try again");
    }

    @ExceptionHandler(PessimisticLockingFailureException.class)
    ResponseEntity<ErrorBody> lockFailure() {
        return error(HttpStatus.CONFLICT,"SEAT_BUSY","Seat is busy; search again");
    }

    @ExceptionHandler(NoSuchElementException.class)
    ResponseEntity<ErrorBody> missing(NoSuchElementException e) {
        return error(HttpStatus.NOT_FOUND,"NOT_FOUND",e.getMessage());
    }

    @ExceptionHandler(ResponseStatusException.class)
    ResponseEntity<ErrorBody> status(ResponseStatusException e) {
        return error(e.getStatusCode(),"HTTP_"+e.getStatusCode().value(),e.getReason());
    }
}
