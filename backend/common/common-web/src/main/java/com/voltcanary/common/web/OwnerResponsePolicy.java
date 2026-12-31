package com.voltcanary.common.web;

import java.util.Map;
import java.util.Objects;
import java.util.function.Consumer;
import java.util.stream.Collectors;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;

/** Exact OK admission and operation-specific failures, including unknown HTTP statuses. */
final class OwnerResponsePolicy implements Consumer<HttpStatusCode> {

    private final OwnerReadFailureCode fallback;
    private final Map<Integer, OwnerReadFailureCode> failures;

    OwnerResponsePolicy(
        OwnerReadFailureCode fallback,
        Map<HttpStatus, OwnerReadFailureCode> failures
    ) {
        this.fallback = Objects.requireNonNull(fallback);
        this.failures = failures
            .entrySet()
            .stream()
            .collect(
                Collectors.toUnmodifiableMap(entry -> entry.getKey().value(), Map.Entry::getValue)
            );
    }

    @Override
    public void accept(HttpStatusCode status) {
        if (status.isSameCodeAs(HttpStatus.OK)) {
            return;
        }
        throw new ConfigurableOwnerReads.Failure(failures.getOrDefault(status.value(), fallback));
    }
}
