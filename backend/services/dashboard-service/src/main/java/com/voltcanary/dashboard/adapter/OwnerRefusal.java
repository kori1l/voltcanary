package com.voltcanary.dashboard.adapter;

import com.voltcanary.dashboard.domain.DashboardFailure;
import com.voltcanary.dashboard.domain.DashboardFailureCode;
import org.springframework.http.HttpStatus;

/** What the refusal of an evidence owner means to the reader of a dashboard. */
enum OwnerRefusal {
    EVIDENCE,
    METERS,
    TABLE,
    RULE_MEASURE;

    DashboardFailure of(int statusCode) {
        HttpStatus status = HttpStatus.resolve(statusCode);
        if (status == null) {
            return unavailable();
        }
        return switch (status) {
            case UNAUTHORIZED, FORBIDDEN -> new DashboardFailure(
                DashboardFailureCode.NO_ACCESS,
                "Current resource access is unavailable"
            );
            case NOT_FOUND -> switch (this) {
                case TABLE -> new DashboardFailure(
                    DashboardFailureCode.NO_ACCESS,
                    "The selected resource is unavailable"
                );
                case RULE_MEASURE -> measureUnavailable();
                case EVIDENCE, METERS -> unavailable();
            };
            case GONE -> this == RULE_MEASURE ? measureUnavailable() : unavailable();
            case BAD_REQUEST, CONFLICT -> this == TABLE
                ? new DashboardFailure(
                      DashboardFailureCode.VALIDATION_ERROR,
                      "Review the table schema and selected fields"
                  )
                : unavailable();
            case UNPROCESSABLE_CONTENT -> this == METERS
                ? new DashboardFailure(
                      DashboardFailureCode.VALIDATION_ERROR,
                      "Review distinct physical meters and their independence; use a supported non-overlapping scope and period"
                  )
                : new DashboardFailure(
                      DashboardFailureCode.LIMIT_EXCEEDED,
                      "Typed owner read requires a narrower supported scope"
                  );
            default -> unavailable();
        };
    }

    static DashboardFailure unavailable() {
        return new DashboardFailure(
            DashboardFailureCode.DEPENDENCY_UNAVAILABLE,
            "Evidence owner is unavailable"
        );
    }

    private static DashboardFailure measureUnavailable() {
        return new DashboardFailure(
            DashboardFailureCode.MEASURE_UNAVAILABLE,
            "The saved rule measure is unavailable"
        );
    }
}
