package com.voltcanary.device.exception;

import com.voltcanary.common.web.Commercial;
import com.voltcanary.common.web.UsageDenied;
import com.voltcanary.device.domain.InvalidRequestException;
import com.voltcanary.device.i18n.DeviceMessages;
import com.voltcanary.device.metrics.DeviceOperationalMetrics;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

@RestControllerAdvice
@RequiredArgsConstructor
@Slf4j
public class DeviceExceptionHandler {

    @ExceptionHandler(UsageDenied.class)
    ResponseEntity<Commercial.Decision> denied(UsageDenied error) {
        return ResponseEntity.status(error.getStatusCode()).body(error.decision());
    }

    private final DeviceOperationalMetrics metrics;

    @ExceptionHandler(AuthenticationFailedException.class)
    ResponseEntity<ApiErrorResponse> handleAuthentication(AuthenticationFailedException exception) {
        metrics.operationRejected("authentication_failed");
        return ResponseEntity.status(HttpStatus.UNAUTHORIZED).body(
            new ApiErrorResponse("authentication_failed", exception.userText())
        );
    }

    @ExceptionHandler(AccountInactiveException.class)
    ResponseEntity<ApiErrorResponse> handleAccountInactive(AccountInactiveException exception) {
        metrics.operationRejected("account_inactive");
        return ResponseEntity.status(HttpStatus.FORBIDDEN).body(
            new ApiErrorResponse("account_inactive", exception.userText())
        );
    }

    @ExceptionHandler(NotFoundException.class)
    ResponseEntity<ApiErrorResponse> handleNotFound(NotFoundException exception) {
        metrics.operationRejected("not_found");
        return ResponseEntity.status(HttpStatus.NOT_FOUND).body(
            new ApiErrorResponse("not_found", exception.userText())
        );
    }

    @ExceptionHandler(OptimisticLockingFailureException.class)
    ResponseEntity<ApiErrorResponse> handleConcurrentChange(
        OptimisticLockingFailureException exception
    ) {
        metrics.operationRejected("concurrent_change");
        return ResponseEntity.status(HttpStatus.CONFLICT).body(
            new ApiErrorResponse("concurrent_change", DeviceMessages.RECORD_CHANGED.text())
        );
    }

    @ExceptionHandler(InvalidRequestException.class)
    ResponseEntity<ApiErrorResponse> handleInvalidRequest(InvalidRequestException exception) {
        return badRequest(exception.userText());
    }

    /** The text of an internal check or a parser is for the log, not for the user. */
    @ExceptionHandler(IllegalArgumentException.class)
    ResponseEntity<ApiErrorResponse> handleBadRequest(IllegalArgumentException exception) {
        log.warn("Request rejected by an internal check: {}", exception.toString());
        return badRequest(DeviceMessages.REQUEST_INVALID.text());
    }

    private ResponseEntity<ApiErrorResponse> badRequest(String message) {
        metrics.operationRejected("bad_request");
        return ResponseEntity.badRequest().body(new ApiErrorResponse("bad_request", message));
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    ResponseEntity<ApiErrorResponse> handleValidation(MethodArgumentNotValidException exception) {
        metrics.operationRejected("validation_failed");
        String message = exception
            .getBindingResult()
            .getFieldErrors()
            .stream()
            .findFirst()
            .map(error -> error.getField() + ": " + error.getDefaultMessage())
            .orElseGet(DeviceMessages.REQUEST_VALIDATION_FAILED::text);

        return ResponseEntity.badRequest().body(new ApiErrorResponse("validation_failed", message));
    }
}
