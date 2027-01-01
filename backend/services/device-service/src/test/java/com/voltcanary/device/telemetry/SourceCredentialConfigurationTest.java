package com.voltcanary.device.telemetry;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.voltcanary.common.events.device.DataSourceProtocol;
import com.voltcanary.common.events.device.DataSourceType;
import com.voltcanary.device.dto.DataSourceRequest;
import java.util.Map;
import org.junit.jupiter.api.Test;

class SourceCredentialConfigurationTest {

    private DataSourceRequest request(Map<String, Object> config) {
        return new DataSourceRequest(
            DataSourceType.values()[0],
            DataSourceProtocol.HTTP_POLLING,
            "source",
            Map.of(),
            config,
            Map.of("sensor", "credential:sensor"),
            null
        );
    }

    @Test
    void refusesInlineValuesEvenWhenTheHeaderNamesADeclaredKey() {
        var profile = request(Map.of("credentialHeaders", Map.of("Authorization", "sensor")));
        var inline = new DataSourceRequest(
            profile.sourceType(),
            profile.protocol(),
            profile.externalId(),
            profile.mapping(),
            profile.adapterConfig(),
            Map.of("sensor", "fixture-secret"),
            null
        );
        assertThatThrownBy(() -> SourceCredentialConfiguration.nonSecretAdapterConfig(inline))
            .isInstanceOf(IllegalArgumentException.class)
            .hasMessageNotContaining("fixture-secret");
    }

    @Test
    void allowsOnlyDeclaredReferencesAndKeepsTheStoredConfigurationIntact() {
        var config = Map.<String, Object>of(
            "url",
            "https://sensor.example/reading",
            "credentialHeaders",
            Map.of("Authorization", "sensor")
        );
        assertThat(
            SourceCredentialConfiguration.nonSecretAdapterConfig(request(config))
        ).containsOnlyKeys("url");
        assertThat(config).containsKey("credentialHeaders");
        assertThatThrownBy(() ->
            SourceCredentialConfiguration.nonSecretAdapterConfig(
                request(Map.of("credentialHeaders", Map.of("Authorization", "undeclared")))
            )
        ).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() ->
            SourceCredentialConfiguration.nonSecretAdapterConfig(
                request(Map.of("headers", Map.of("Authorization", "inline-secret")))
            )
        ).isInstanceOf(IllegalArgumentException.class);
    }
}
