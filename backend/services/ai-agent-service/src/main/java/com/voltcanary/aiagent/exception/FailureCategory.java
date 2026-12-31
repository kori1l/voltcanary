package com.voltcanary.aiagent.exception;

import com.voltcanary.common.business.failure.ApplicationFailure;
import com.voltcanary.common.business.failure.FailureCode;
import com.voltcanary.common.business.failure.FailureKind;
import com.voltcanary.common.web.ApplicationFailureHandler;
import java.util.Arrays;
import java.util.Optional;
import org.springframework.web.server.ResponseStatusException;

/** The category of a failed turn, such as HTTP_404. It is stored with the turn and shown to users. */
public final class FailureCategory {

    private static final String STATUS_PREFIX = "HTTP_";
    private static final String UNEXPECTED = "PLANNING_FAILED";

    /** A stored failure repeated for a request that was already answered with it. */
    private record Recorded(FailureKind kind) implements FailureCode {
        @Override
        public String name() {
            return "RECORDED_PLANNING_FAILURE";
        }
    }

    private FailureCategory() {}

    /** Empty for an unexpected failure. Shared web clients still report theirs as HTTP exceptions. */
    public static Optional<FailureKind> kindOf(RuntimeException failure) {
        return switch (failure) {
            case ApplicationFailure expected -> Optional.of(expected.kind());
            case ResponseStatusException response -> Arrays.stream(FailureKind.values())
                .filter(kind ->
                    ApplicationFailureHandler.status(kind).isSameCodeAs(response.getStatusCode())
                )
                .findFirst();
            default -> Optional.empty();
        };
    }

    public static String of(RuntimeException failure) {
        return kindOf(failure).map(FailureCategory::stored).orElse(UNEXPECTED);
    }

    public static ApplicationFailure recorded(String category, String diagnostic) {
        var kind = Arrays.stream(FailureKind.values())
            .filter(value -> stored(value).equals(category))
            .findFirst()
            .orElse(FailureKind.UNAVAILABLE);
        return new ApplicationFailure(new Recorded(kind), diagnostic);
    }

    private static String stored(FailureKind kind) {
        return STATUS_PREFIX + ApplicationFailureHandler.status(kind).value();
    }
}
