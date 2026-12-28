package com.voltcanary.dashboard.controller;

import com.voltcanary.dashboard.domain.DashboardFailure;
import jakarta.servlet.http.HttpServletRequest;
import java.time.Instant;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

@RestControllerAdvice
public class DashboardErrorHandler {

    public record FieldError(String field, String message) {}

    public record ErrorResponse(
        String code,
        String message,
        List<FieldError> errors,
        String path,
        String correlationId,
        Instant timestamp
    ) {}

    @ExceptionHandler(DashboardFailure.class)
    public ResponseEntity<ErrorResponse> domain(
        DashboardFailure failure,
        HttpServletRequest request
    ) {
        HttpStatus status = switch (failure.code()) {
            case "NOT_FOUND" -> HttpStatus.NOT_FOUND;
            case "UNAUTHENTICATED" -> HttpStatus.UNAUTHORIZED;
            case "ACTOR_INACTIVE", "NO_ACCESS" -> HttpStatus.FORBIDDEN;
            case
                "OWNERSHIP_UNAVAILABLE",
                "DEPENDENCY_UNAVAILABLE",
                "DEPENDENCY_OWNER_UNAVAILABLE",
                "READ_TIMEOUT",
                "INVALID_READ_RESPONSE" -> HttpStatus.SERVICE_UNAVAILABLE;
            case "CONFLICT" -> HttpStatus.CONFLICT;
            case "SNAPSHOT_EXPIRED" -> HttpStatus.GONE;
            case "PRECONDITION_REQUIRED" -> HttpStatus.PRECONDITION_REQUIRED;
            case
                "QUOTA_EXCEEDED",
                "VALIDATION_ERROR",
                "LIMIT_EXCEEDED" -> HttpStatus.UNPROCESSABLE_CONTENT;
            default -> HttpStatus.INTERNAL_SERVER_ERROR;
        };
        return ResponseEntity.status(status).body(
            new ErrorResponse(
                failure.code(),
                failure.getMessage(),
                failure.field() == null
                    ? List.of()
                    : List.of(new FieldError(failure.field(), failure.getMessage())),
                request.getRequestURI(),
                request.getHeader("X-Correlation-Id"),
                Instant.now()
            )
        );
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<ErrorResponse> invalidBody(
        HttpMessageNotReadableException ignored,
        HttpServletRequest request
    ) {
        return ResponseEntity.badRequest().body(invalid(ignored, request).getBody());
    }

    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    public ResponseEntity<ErrorResponse> invalid(Exception ignored, HttpServletRequest request) {
        return domain(
            new DashboardFailure(
                "VALIDATION_ERROR",
                "Request contains invalid typed values",
                "request"
            ),
            request
        );
    }
}
