package com.voltcanary.analytics;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;

import com.voltcanary.analytics.domain.AnalyticsFailure;
import com.voltcanary.analytics.service.AuthenticatedUser;
import com.voltcanary.common.business.failure.ApplicationFailure;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

class AuthenticatedUserTest {

    @Test
    void readsTheUserId() {
        UUID user = UUID.randomUUID();

        assertThat(AuthenticatedUser.id(user.toString())).isEqualTo(user);
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = "not-a-user")
    void rejectsRequestsWithoutAValidUser(String userId) {
        assertThatExceptionOfType(ApplicationFailure.class)
            .isThrownBy(() -> AuthenticatedUser.id(userId))
            .withMessage("Missing authenticated user")
            .satisfies(failure ->
                assertThat(failure.code()).isEqualTo(AnalyticsFailure.USER_REQUIRED)
            );
    }
}
