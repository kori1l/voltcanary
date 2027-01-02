package com.voltcanary.aiagent.service;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvFileSource;

/** The shortcuts that read a message without a model understand each platform language. */
class RecognizedRequestsTest {

    private enum Kind {
        DASHBOARD,
        PERIOD,
        DEVICE,
        NOT_DEVICE,
        DEVICE_NAME,
        DASHBOARD_NAME,
        DASHBOARD_ID,
    }

    @ParameterizedTest(name = "{0} {1}: {2}")
    @CsvFileSource(resources = "/recognized-requests.csv", delimiter = '|', quoteCharacter = '`')
    void recognizes(String language, Kind kind, String message, String expected) {
        switch (kind) {
            case DASHBOARD -> {
                assertThat(DashboardPlanningContext.recognizesDashboard(message)).isTrue();
                assertThat(CreationPeriod.explicitOrProposed(message, null)).isEqualTo(expected);
            }
            case PERIOD -> assertThat(CreationPeriod.explicitOrProposed(message, null)).isEqualTo(
                expected
            );
            case DEVICE -> assertThat(DeviceTaskContext.requested(message)).isTrue();
            case NOT_DEVICE -> assertThat(DeviceTaskContext.requested(message)).isFalse();
            case DEVICE_NAME -> assertThat(DeviceTaskContext.explicitName(message)).isEqualTo(
                expected
            );
            case DASHBOARD_NAME -> assertThat(
                DashboardTaskName.standaloneCommand(message)
            ).isEqualTo(expected);
            case DASHBOARD_ID -> assertThat(
                ExplicitDashboardLookup.referenceIn(message).orElseThrow()
            ).hasToString(expected);
        }
    }
}
