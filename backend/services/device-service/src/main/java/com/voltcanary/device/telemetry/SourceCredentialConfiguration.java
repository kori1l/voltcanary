package com.voltcanary.device.telemetry;

import com.voltcanary.common.events.device.DataSourceProtocol;
import com.voltcanary.device.domain.InvalidRequestException;
import com.voltcanary.device.dto.DataSourceRequest;
import com.voltcanary.device.i18n.DeviceMessages;
import java.util.LinkedHashMap;
import java.util.Map;

/** Distinguishes declared credential references from inline secret-bearing configuration. */
final class SourceCredentialConfiguration {

    private static final java.util.regex.Pattern GRANT_REFERENCE = java.util.regex.Pattern.compile(
        "(?:credential:|vault://)[A-Za-z0-9][A-Za-z0-9._/-]{0,254}"
    );

    private SourceCredentialConfiguration() {}

    static Map<String, Object> nonSecretAdapterConfig(DataSourceRequest request) {
        if (request.credentialReferences() != null) {
            for (String reference : request.credentialReferences().values()) {
                if (reference == null || !GRANT_REFERENCE.matcher(reference).matches()) {
                    throw new IllegalArgumentException("Invalid connector credential reference");
                }
            }
        }
        var config = new LinkedHashMap<String, Object>(
            request.adapterConfig() == null ? Map.of() : request.adapterConfig()
        );
        if (
            request.protocol() == DataSourceProtocol.HTTP_POLLING &&
            config.containsKey("credentialHeaders")
        ) {
            Object value = config.remove("credentialHeaders");
            if (!(value instanceof Map<?, ?> headers) || headers.size() > 32) {
                throw new InvalidRequestException(
                    DeviceMessages.CREDENTIAL_HEADERS_NOT_A_BOUNDED_MAP
                );
            }
            headers.forEach((header, reference) -> {
                if (
                    !(header instanceof String name) ||
                    !name.matches("[!#$%&'*+.^_`|~0-9A-Za-z-]{1,128}") ||
                    !(reference instanceof String key) ||
                    request.credentialReferences() == null ||
                    !request.credentialReferences().containsKey(key)
                ) {
                    throw new InvalidRequestException(
                        DeviceMessages.CREDENTIAL_HEADER_REFERENCE_UNDECLARED
                    );
                }
            });
        }
        if (
            config.get("headers") instanceof Map<?, ?> headers &&
            headers
                .keySet()
                .stream()
                .anyMatch(key ->
                    String.valueOf(key).matches(
                        "(?i).*(authorization|cookie|api.?key|token|secret).*"
                    )
                )
        ) {
            throw new InvalidRequestException(DeviceMessages.SENSITIVE_HEADER_REQUIRES_REFERENCE);
        }
        return config;
    }
}
