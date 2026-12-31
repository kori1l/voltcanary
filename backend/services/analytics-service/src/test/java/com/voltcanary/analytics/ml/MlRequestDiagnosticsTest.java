package com.voltcanary.analytics.ml;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.http.HttpTimeoutException;
import org.junit.jupiter.api.Test;
import org.springframework.web.client.ResourceAccessException;

class MlRequestDiagnosticsTest {

    @Test
    void transportDiagnosticsRetainCauseTypesWithoutPrivateExceptionMessages() {
        var failure = new ResourceAccessException(
            "private-url-secret",
            new HttpTimeoutException("private-body-secret")
        );
        assertThat(MlRequestDiagnostics.causes(failure))
            .isEqualTo("ResourceAccessException/HttpTimeoutException")
            .doesNotContain("secret");
    }
}
