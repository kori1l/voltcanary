package com.voltcanary.dashboard.adapter;

import static org.assertj.core.api.Assertions.assertThat;

import com.voltcanary.dashboard.domain.DashboardFailureCode;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/** The same status means something else for a table, a meter set and a saved measure. */
class OwnerRefusalTest {

    @ParameterizedTest
    @CsvSource({
        "EVIDENCE, 401, NO_ACCESS",
        "TABLE, 403, NO_ACCESS",
        "EVIDENCE, 404, DEPENDENCY_UNAVAILABLE",
        "TABLE, 404, NO_ACCESS",
        "RULE_MEASURE, 404, MEASURE_UNAVAILABLE",
        "RULE_MEASURE, 410, MEASURE_UNAVAILABLE",
        "TABLE, 410, DEPENDENCY_UNAVAILABLE",
        "TABLE, 400, VALIDATION_ERROR",
        "TABLE, 409, VALIDATION_ERROR",
        "EVIDENCE, 409, DEPENDENCY_UNAVAILABLE",
        "EVIDENCE, 422, LIMIT_EXCEEDED",
        "METERS, 422, VALIDATION_ERROR",
        "RULE_MEASURE, 422, LIMIT_EXCEEDED",
        "EVIDENCE, 500, DEPENDENCY_UNAVAILABLE",
        "METERS, 599, DEPENDENCY_UNAVAILABLE",
    })
    void explainsARefusal(OwnerRefusal read, int status, DashboardFailureCode expected) {
        assertThat(read.of(status).code()).isEqualTo(expected);
    }
}
