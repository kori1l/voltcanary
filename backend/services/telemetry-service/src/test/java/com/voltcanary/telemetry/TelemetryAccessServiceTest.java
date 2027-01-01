package com.voltcanary.telemetry;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.voltcanary.common.business.failure.ApplicationFailure;
import com.voltcanary.telemetry.config.TelemetryAuthorizationProperties;
import com.voltcanary.telemetry.domain.TelemetryFailure;
import com.voltcanary.telemetry.service.TelemetryAccessService;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class TelemetryAccessServiceTest {

    @Test
    void validInternalServiceTokenAllowsReadWithoutUserHeaders() {
        TelemetryAccessService accessService = accessService("internal-token");

        accessService.requireReadAccess(UUID.randomUUID(), null, null, "corr-1", "internal-token");
    }

    @Test
    void missingInternalServiceTokenStillRequiresAuthenticatedUser() {
        TelemetryAccessService accessService = accessService("internal-token");

        assertThatThrownBy(() ->
            accessService.requireReadAccess(UUID.randomUUID(), null, null, "corr-1", null)
        ).isInstanceOfSatisfying(ApplicationFailure.class, exception ->
            assertThat(exception.code()).isEqualTo(TelemetryFailure.USER_REQUIRED)
        );
    }

    private TelemetryAccessService accessService(String internalServiceToken) {
        TelemetryAuthorizationProperties properties = new TelemetryAuthorizationProperties();
        properties.setEnabled(true);
        properties.setDeviceServiceBaseUrl("http://device-service");
        properties.setInternalServiceToken(internalServiceToken);
        return new TelemetryAccessService(
            properties,
            com.voltcanary.common.web.JacksonRestClients.builder()
        );
    }
}
