package com.voltcanary.aiagent.exception;

import com.voltcanary.aiagent.security.AuthenticationFailedException;
import com.voltcanary.common.web.ApplicationFailureHandler;
import java.util.Map;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/** Goes first: the shared handler would also accept the more specific failures of this service. */
@Order(Ordered.HIGHEST_PRECEDENCE)
@RestControllerAdvice
public class AiAgentExceptionHandler {

    @ExceptionHandler(com.voltcanary.common.web.UsageDenied.class)
    org.springframework.http.ResponseEntity<com.voltcanary.common.web.Commercial.Decision> denied(
        com.voltcanary.common.web.UsageDenied error
    ) {
        return org.springframework.http.ResponseEntity.status(error.getStatusCode()).body(
            error.decision()
        );
    }

    @ExceptionHandler(com.voltcanary.aiagent.orchestration.plan.IntentPlans.Rejected.class)
    ResponseEntity<Map<String, String>> handleIntentPlan(
        com.voltcanary.aiagent.orchestration.plan.IntentPlans.Rejected exception
    ) {
        return ResponseEntity.status(ApplicationFailureHandler.status(exception.kind())).body(
            Map.of("code", exception.getMessage(), "message", exception.getMessage())
        );
    }

    @ExceptionHandler(ModelPlanningFailedException.class)
    ResponseEntity<Map<String, String>> handleModelPlanning(
        ModelPlanningFailedException exception
    ) {
        return ResponseEntity.status(ApplicationFailureHandler.status(exception.kind())).body(
            Map.of("code", exception.code().name(), "message", exception.getMessage())
        );
    }

    @ExceptionHandler(AuthenticationFailedException.class)
    ResponseEntity<Map<String, String>> handleAuthentication(
        AuthenticationFailedException exception
    ) {
        return ResponseEntity.status(HttpStatus.UNAUTHORIZED).body(
            Map.of("error", exception.getMessage())
        );
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    ResponseEntity<Map<String, String>> handleValidation(
        MethodArgumentNotValidException exception
    ) {
        return ResponseEntity.badRequest().body(Map.of("error", "Invalid request"));
    }
}
