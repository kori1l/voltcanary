package com.voltcanary.common.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.mock.env.MockEnvironment;

class InternalServiceTokenGuardTest {

    private static final String PRIVATE_TOKEN = "private-value-of-this-installation";

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = { " ", "dev-internal-token", "change_me_internal_token" })
    void aMissingOrPublishedTokenStopsTheStartOutsideTheLocalProfile(String token) {
        assertThatThrownBy(() -> check(token))
            .isInstanceOf(IllegalStateException.class)
            .hasMessageContaining(InternalServiceToken.PROPERTY)
            .hasMessageNotContaining("dev-internal-token")
            .hasMessageNotContaining("change_me_internal_token");
    }

    @Test
    void aPrivateTokenIsAcceptedAndLocalDevelopmentNeedsNone() {
        assertThatCode(() -> check(PRIVATE_TOKEN)).doesNotThrowAnyException();
        assertThatCode(() -> check("dev-internal-token", "local")).doesNotThrowAnyException();
    }

    @Test
    void anUnsetExpectedTokenMatchesNothing() {
        assertThat(InternalServiceToken.matches(null, null)).isFalse();
        assertThat(InternalServiceToken.matches("", "")).isFalse();
        assertThat(InternalServiceToken.matches(PRIVATE_TOKEN, null)).isFalse();
        assertThat(InternalServiceToken.matches(PRIVATE_TOKEN, "other")).isFalse();
        assertThat(InternalServiceToken.matches(PRIVATE_TOKEN, PRIVATE_TOKEN)).isTrue();
    }

    private static void check(String token, String... profiles) {
        var environment = new MockEnvironment();
        environment.setActiveProfiles(profiles);
        if (token != null) {
            environment.setProperty(InternalServiceToken.PROPERTY, token);
        }
        new InternalServiceTokenGuard().postProcessEnvironment(environment, null);
    }
}
