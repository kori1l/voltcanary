package com.voltcanary.aiagent.exception;

import static org.assertj.core.api.Assertions.assertThat;

import com.voltcanary.aiagent.domain.AiAgentFailure;
import com.voltcanary.common.business.failure.FailureKind;
import com.voltcanary.common.web.ApplicationFailureHandler;
import com.voltcanary.common.web.Commercial;
import com.voltcanary.common.web.CommercialClient;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

/** The text is stored with failed turns, so it must stay the same. */
class FailureCategoryTest {

    @Test
    void aFailureOfThisServiceKeepsItsStatusInTheCategory() {
        assertThat(
            FailureCategory.of(AiAgentFailure.PLAN_NOT_FOUND.because("Plan not found"))
        ).isEqualTo("HTTP_404");
    }

    @Test
    void aRefusalOfTheSharedUsageClientKeepsItsStatusToo() {
        assertThat(
            FailureCategory.of(CommercialClient.conflict(Commercial.Meter.DEVICE))
        ).isEqualTo("HTTP_409");
    }

    @Test
    void anUnexpectedFailureShowsNoDetail() {
        assertThat(FailureCategory.of(new IllegalStateException("private detail"))).isEqualTo(
            "PLANNING_FAILED"
        );
    }

    @ParameterizedTest
    @EnumSource(FailureKind.class)
    void aRecordedCategoryRepeatsTheSameKindOfFailure(FailureKind kind) {
        var category = "HTTP_" + ApplicationFailureHandler.status(kind).value();
        assertThat(FailureCategory.recorded(category, "again").kind()).isEqualTo(kind);
    }

    @Test
    void anUnknownRecordedCategoryIsUnavailable() {
        assertThat(FailureCategory.recorded("PLANNING_FAILED", "again").kind()).isEqualTo(
            FailureKind.UNAVAILABLE
        );
        assertThat(FailureCategory.recorded(null, "again").kind()).isEqualTo(
            FailureKind.UNAVAILABLE
        );
    }
}
