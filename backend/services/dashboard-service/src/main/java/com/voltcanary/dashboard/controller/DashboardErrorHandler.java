package com.voltcanary.dashboard.controller;

import com.voltcanary.common.web.ApplicationFailureHandler;
import com.voltcanary.dashboard.domain.DashboardFailure;
import com.voltcanary.dashboard.domain.DashboardFailureCode;
import com.voltcanary.dashboard.failure.DashboardFailureText;
import jakarta.servlet.http.HttpServletRequest;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

@RequiredArgsConstructor
@RestControllerAdvice
public class DashboardErrorHandler {

    private final Clock clock;

    public record FieldError(String field, String message) {}

    public record ErrorResponse(
        DashboardFailureCode code,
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
        return ResponseEntity.status(ApplicationFailureHandler.status(failure.code().kind())).body(
            new ErrorResponse(
                failure.code(),
                DashboardFailureText.of(failure),
                failure.field() == null
                    ? List.of()
                    : List.of(new FieldError(failure.field(), DashboardFailureText.of(failure))),
                request.getRequestURI(),
                request.getHeader("X-Correlation-Id"),
                clock.instant()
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
                DashboardFailureCode.VALIDATION_ERROR,
                "Request contains invalid typed values",
                "request"
            ),
            request
        );
    }
}
