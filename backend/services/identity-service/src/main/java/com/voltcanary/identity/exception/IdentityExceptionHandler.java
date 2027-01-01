package com.voltcanary.identity.exception;

import com.voltcanary.common.business.failure.ApplicationFailure;
import com.voltcanary.common.web.ApplicationFailureHandler;
import com.voltcanary.identity.i18n.IdentityMessages;
import com.voltcanary.identity.i18n.UserFacing;
import jakarta.servlet.http.HttpServletRequest;
import java.time.Clock;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.resource.NoResourceFoundException;

@RestControllerAdvice
@RequiredArgsConstructor
@Slf4j
public class IdentityExceptionHandler {

    private final Clock clock;

    @ExceptionHandler(OptimisticLockingFailureException.class)
    ResponseEntity<ApiErrorResponse> handleConcurrentUpdate(HttpServletRequest request) {
        return ResponseEntity.status(HttpStatus.CONFLICT).body(
            error("concurrent_update", IdentityMessages.USER_CHANGED.text(), request)
        );
    }

    @ExceptionHandler(DuplicateEmailException.class)
    ResponseEntity<ApiErrorResponse> handleDuplicateEmail(
        DuplicateEmailException exception,
        HttpServletRequest request
    ) {
        return ResponseEntity.status(HttpStatus.CONFLICT).body(
            error("duplicate_email", IdentityMessages.EMAIL_ALREADY_REGISTERED.text(), request)
        );
    }

    @ExceptionHandler(AuthenticationFailedException.class)
    ResponseEntity<ApiErrorResponse> handleAuthenticationFailed(
        AuthenticationFailedException exception,
        HttpServletRequest request
    ) {
        return ResponseEntity.status(HttpStatus.UNAUTHORIZED).body(
            error("authentication_failed", userText(exception), request)
        );
    }

    @ExceptionHandler(AuthorizationFailedException.class)
    ResponseEntity<ApiErrorResponse> handleAuthorizationFailed(
        AuthorizationFailedException exception,
        HttpServletRequest request
    ) {
        return ResponseEntity.status(HttpStatus.FORBIDDEN).body(
            error("authorization_failed", userText(exception), request)
        );
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    ResponseEntity<ApiErrorResponse> handleValidation(
        MethodArgumentNotValidException exception,
        HttpServletRequest request
    ) {
        String message = exception
            .getBindingResult()
            .getFieldErrors()
            .stream()
            .findFirst()
            .map(error -> error.getField() + ": " + error.getDefaultMessage())
            .orElseGet(IdentityMessages.REQUEST_VALIDATION_FAILED::text);

        return ResponseEntity.badRequest().body(error("validation_failed", message, request));
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    ResponseEntity<ApiErrorResponse> handleUnreadableMessage(
        HttpMessageNotReadableException exception,
        HttpServletRequest request
    ) {
        return ResponseEntity.badRequest().body(
            error("bad_request", IdentityMessages.REQUEST_BODY_INVALID.text(), request)
        );
    }

    @ExceptionHandler(HttpRequestMethodNotSupportedException.class)
    ResponseEntity<ApiErrorResponse> handleMethodNotSupported(
        HttpRequestMethodNotSupportedException exception,
        HttpServletRequest request
    ) {
        return ResponseEntity.status(HttpStatus.METHOD_NOT_ALLOWED).body(
            error("method_not_allowed", IdentityMessages.METHOD_NOT_SUPPORTED.text(), request)
        );
    }

    @ExceptionHandler(NoResourceFoundException.class)
    ResponseEntity<ApiErrorResponse> handleNoResourceFound(
        NoResourceFoundException exception,
        HttpServletRequest request
    ) {
        return ResponseEntity.status(HttpStatus.NOT_FOUND).body(
            error("not_found", IdentityMessages.RESOURCE_NOT_FOUND.text(), request)
        );
    }

    @ExceptionHandler(ApplicationFailure.class)
    ResponseEntity<ApiErrorResponse> handleApplicationFailure(
        ApplicationFailure failure,
        HttpServletRequest request
    ) {
        return ResponseEntity.status(ApplicationFailureHandler.status(failure.kind())).body(
            error("downstream_unavailable", userText(failure), request)
        );
    }

    @ExceptionHandler(ResponseStatusException.class)
    ResponseEntity<ApiErrorResponse> handleResponseStatus(
        ResponseStatusException exception,
        HttpServletRequest request
    ) {
        return ResponseEntity.status(exception.getStatusCode()).body(
            error("downstream_unavailable", userText(exception), request)
        );
    }

    @ExceptionHandler(Exception.class)
    ResponseEntity<ApiErrorResponse> handleUnexpected(
        Exception exception,
        HttpServletRequest request
    ) {
        log.error("Unhandled identity-service exception", exception);
        return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).body(
            error("internal_error", IdentityMessages.INTERNAL_SERVER_ERROR.text(), request)
        );
    }

    /** Only a reason of this service is shown; a text of a library may be technical. */
    private static String userText(Exception exception) {
        if (exception instanceof UserFacing reason) {
            return reason.userMessage().text();
        }
        log.warn("Request refused without a text for the user: {}", exception.toString());
        return IdentityMessages.REQUEST_FAILED.text();
    }

    private ApiErrorResponse error(String code, String message, HttpServletRequest request) {
        return new ApiErrorResponse(
            code,
            message,
            request.getRequestURI(),
            correlationId(request),
            clock.instant()
        );
    }

    private String correlationId(HttpServletRequest request) {
        String correlationId = request.getHeader("X-Correlation-Id");
        if (correlationId != null && !correlationId.isBlank()) {
            return correlationId.trim();
        }
        String requestId = request.getHeader("X-Request-Id");
        return requestId == null || requestId.isBlank() ? null : requestId.trim();
    }
}
