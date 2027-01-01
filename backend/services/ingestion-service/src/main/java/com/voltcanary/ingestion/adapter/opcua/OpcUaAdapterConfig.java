package com.voltcanary.ingestion.adapter.opcua;

import com.voltcanary.common.business.source.ConnectorProfile.OpcValue;
import com.voltcanary.common.business.source.OpcUaAuthenticationMode;
import com.voltcanary.common.business.source.OpcUaTimestampPolicy;
import com.voltcanary.ingestion.adapter.api.SourceRuntimeConfig;
import com.voltcanary.ingestion.adapter.http.CredentialProvider;
import java.math.BigDecimal;
import java.net.URI;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.eclipse.milo.opcua.stack.core.security.SecurityPolicy;
import org.eclipse.milo.opcua.stack.core.types.builtin.unsigned.UInteger;
import org.eclipse.milo.opcua.stack.core.types.enumerated.MessageSecurityMode;
import org.springframework.boot.convert.DurationStyle;

public record OpcUaAdapterConfig(
    URI endpoint,
    String endpointReference,
    SecurityPolicy securityPolicy,
    MessageSecurityMode securityMode,
    OpcUaAuthenticationMode authenticationMode,
    String usernameCredentialRef,
    String passwordCredentialRef,
    String clientCertificateRef,
    String privateKeyRef,
    String trustListRef,
    String applicationCertificateRef,
    String applicationPrivateKeyRef,
    Duration sessionTimeout,
    Duration publishingInterval,
    Duration samplingInterval,
    int queueSize,
    OpcUaTimestampPolicy timestampPolicy,
    List<OpcUaNodeMapping> nodes,
    CredentialProvider.Access credentialAccess
) {
    private static final Duration DEFAULT_SESSION_TIMEOUT = Duration.ofSeconds(30);
    private static final Duration DEFAULT_PUBLISH_INTERVAL = Duration.ofSeconds(1);
    private static final Duration MIN_INTERVAL = Duration.ofMillis(1);
    private static final Duration MAX_INTERVAL = Duration.ofMillis(UInteger.MAX_VALUE);
    private static final int DEFAULT_ITEM_QUEUE = 10;
    private static final int MAX_ITEM_QUEUE = 10_000;

    static OpcUaAdapterConfig from(SourceRuntimeConfig sourceRuntimeConfig) {
        return from(sourceRuntimeConfig, null);
    }

    static OpcUaAdapterConfig from(
        SourceRuntimeConfig sourceRuntimeConfig,
        CredentialProvider provider
    ) {
        sourceRuntimeConfig.profile().opcUa().requireConfigured();
        if (!"v1".equalsIgnoreCase(sourceRuntimeConfig.adapterConfigSchemaVersion())) {
            throw new IllegalArgumentException("Unsupported OPC UA adapter config schema version");
        }
        Map<String, Object> config = sourceRuntimeConfig.adapterConfig();
        Map<String, String> refs = sourceRuntimeConfig.credentialReferences();
        URI endpoint = endpoint(sourceRuntimeConfig, provider);
        OpcUaAuthenticationMode authMode = enumValue(
            OpcUaAuthenticationMode.class,
            string(config, "authenticationMode", OpcUaAuthenticationMode.ANONYMOUS.name()),
            "authenticationMode"
        );
        validateAuth(refs, authMode);
        SessionSecurity session = sessionSecurity(config, refs, authMode);
        Timing timing = timing(config);
        int queueSize = integer(config, "queueSize", DEFAULT_ITEM_QUEUE);
        if (queueSize < 1 || queueSize > MAX_ITEM_QUEUE) {
            throw new IllegalArgumentException("OPC UA queueSize must be between 1 and 10000");
        }
        return new OpcUaAdapterConfig(
            endpoint,
            clean(string(config, "endpointReference", null)),
            session.policy(),
            session.mode(),
            authMode,
            clean(refs.get("username")),
            clean(refs.get("password")),
            clean(refs.get("clientCertificate")),
            clean(refs.get("privateKey")),
            clean(refs.get("trustList")),
            clean(refs.get("applicationCertificate")),
            clean(refs.get("applicationPrivateKey")),
            timing.session(),
            timing.publishing(),
            timing.sampling(),
            queueSize,
            enumValue(
                OpcUaTimestampPolicy.class,
                string(config, "timestampPolicy", OpcUaTimestampPolicy.SOURCE_TIME.name()),
                "timestampPolicy"
            ),
            nodes(sourceRuntimeConfig.mapping()),
            new CredentialProvider.Access(
                sourceRuntimeConfig.accountId(),
                sourceRuntimeConfig.dataSourceId(),
                endpoint
            )
        );
    }

    private record SessionSecurity(SecurityPolicy policy, MessageSecurityMode mode) {}

    private record Timing(Duration session, Duration publishing, Duration sampling) {}

    /** The endpoint of the configuration, or the one granted to its reference. */
    private static URI endpoint(SourceRuntimeConfig source, CredentialProvider provider) {
        Map<String, Object> config = source.adapterConfig();
        String endpointUrl = string(config, "endpointUrl", null);
        if (endpointUrl == null) {
            endpointUrl = string(config, "endpoint", null);
        }
        String endpointReference = clean(string(config, "endpointReference", null));
        if (endpointReference != null) {
            if (clean(endpointUrl) != null) {
                throw new IllegalArgumentException("endpointReference");
            }
            if (provider == null) {
                throw new SecurityException("endpointReference");
            }
            endpointUrl = provider
                .endpoint(endpointReference, source.accountId(), source.dataSourceId())
                .orElseThrow(SecurityException::new)
                .toString();
        }
        if (
            (endpointUrl == null || endpointUrl.isBlank()) &&
            (endpointReference == null || endpointReference.isBlank())
        ) {
            throw new IllegalArgumentException(
                "OPC UA endpointUrl or endpointReference is required"
            );
        }
        URI endpoint =
            endpointUrl == null || endpointUrl.isBlank() ? null : URI.create(endpointUrl.trim());
        if (
            endpoint == null ||
            !"opc.tcp".equalsIgnoreCase(endpoint.getScheme()) ||
            endpoint.getHost() == null ||
            endpoint.getUserInfo() != null ||
            endpoint.getFragment() != null
        ) {
            throw new IllegalArgumentException("OPC UA endpointUrl must use opc.tcp");
        }
        return endpoint;
    }

    private static SessionSecurity sessionSecurity(
        Map<String, Object> config,
        Map<String, String> refs,
        OpcUaAuthenticationMode authMode
    ) {
        var policy = SecurityPolicy.valueOf(
            string(config, "securityPolicy", SecurityPolicy.None.name())
        );
        var defaultMode =
            policy == SecurityPolicy.None
                ? MessageSecurityMode.None
                : MessageSecurityMode.SignAndEncrypt;
        var mode = MessageSecurityMode.valueOf(string(config, "securityMode", defaultMode.name()));
        if (
            (policy != SecurityPolicy.None && policy != SecurityPolicy.Basic256Sha256) ||
            (policy == SecurityPolicy.None) != (mode == MessageSecurityMode.None) ||
            (mode != MessageSecurityMode.None &&
                mode != MessageSecurityMode.Sign &&
                mode != MessageSecurityMode.SignAndEncrypt) ||
            (policy == SecurityPolicy.None && authMode != OpcUaAuthenticationMode.ANONYMOUS)
        ) {
            throw new IllegalArgumentException("securityMode");
        }
        if (
            policy != SecurityPolicy.None &&
            (clean(refs.get("trustList")) == null ||
                clean(refs.get("applicationCertificate")) == null ||
                clean(refs.get("applicationPrivateKey")) == null)
        ) {
            throw new IllegalArgumentException(
                "applicationCertificate, applicationPrivateKey, trustList"
            );
        }
        if (policy == SecurityPolicy.None && !refs.isEmpty()) {
            throw new IllegalArgumentException("credentialReferences");
        }
        return new SessionSecurity(policy, mode);
    }

    private static Timing timing(Map<String, Object> config) {
        Duration sessionTimeout = duration(config, "sessionTimeout", DEFAULT_SESSION_TIMEOUT);
        Duration publishingInterval = duration(
            config,
            "publishingInterval",
            DEFAULT_PUBLISH_INTERVAL
        );
        Duration samplingInterval = duration(config, "samplingInterval", publishingInterval);
        if (!validInterval(sessionTimeout)) {
            throw new IllegalArgumentException("OPC UA sessionTimeout must be positive");
        }
        if (!validInterval(publishingInterval)) {
            throw new IllegalArgumentException("OPC UA publishingInterval must be positive");
        }
        if (!validInterval(samplingInterval)) {
            throw new IllegalArgumentException("OPC UA samplingInterval must be positive");
        }
        return new Timing(sessionTimeout, publishingInterval, samplingInterval);
    }

    private static boolean validInterval(Duration interval) {
        return interval.compareTo(MIN_INTERVAL) >= 0 && interval.compareTo(MAX_INTERVAL) <= 0;
    }

    private static void validateAuth(
        Map<String, String> credentialReferences,
        OpcUaAuthenticationMode authMode
    ) {
        if (
            authMode == OpcUaAuthenticationMode.USERNAME &&
            (clean(credentialReferences.get("username")) == null ||
                clean(credentialReferences.get("password")) == null)
        ) {
            throw new IllegalArgumentException(
                "OPC UA username authentication requires username and password references"
            );
        }
        if (
            authMode == OpcUaAuthenticationMode.CERTIFICATE &&
            (clean(credentialReferences.get("clientCertificate")) == null ||
                clean(credentialReferences.get("privateKey")) == null)
        ) {
            throw new IllegalArgumentException(
                "OPC UA certificate authentication requires clientCertificate and privateKey references"
            );
        }
    }

    private static List<OpcUaNodeMapping> nodes(Map<String, Object> mapping) {
        Object value = mapping.get("nodes");
        if (!(value instanceof List<?> rawNodes) || rawNodes.isEmpty()) {
            throw new IllegalArgumentException("OPC UA mapping nodes must be a non-empty array");
        }
        List<OpcUaNodeMapping> nodes = new ArrayList<>();
        var metrics = new HashSet<String>();
        for (Object item : rawNodes) {
            if (!(item instanceof Map<?, ?> raw)) {
                throw new IllegalArgumentException("OPC UA node mapping entries must be objects");
            }
            var mappingEntry = node(raw);
            if (!metrics.add(mappingEntry.metric())) {
                throw new IllegalArgumentException("metric");
            }
            nodes.add(mappingEntry);
        }
        return List.copyOf(nodes);
    }

    private static OpcUaNodeMapping node(Map<?, ?> raw) {
        String metric = requiredString(raw, "metric");
        String nodeId = string(raw, "nodeId", null);
        String browsePath = string(raw, "browsePath", null);
        if ((clean(nodeId) == null) == (clean(browsePath) == null)) {
            throw new IllegalArgumentException("OPC UA nodeId or browsePath is required");
        }
        return new OpcUaNodeMapping(
            metric,
            clean(nodeId),
            clean(string(raw, "namespaceUri", null)),
            clean(browsePath),
            enumValue(OpcValue.class, string(raw, "dataType", OpcValue.AUTO.name()), "dataType"),
            decimal(raw, "scale", 1.0),
            decimal(raw, "offset", 0.0),
            clean(string(raw, "unit", null))
        );
    }

    private static String requiredString(Map<?, ?> config, String key) {
        String value = string(config, key, null);
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException("OPC UA " + key + " is required");
        }
        return value.trim();
    }

    private static String string(Map<?, ?> config, String key, String fallback) {
        Object value = config.get(key);
        if (value == null) {
            return fallback;
        }
        if (!(value instanceof String text)) {
            throw new IllegalArgumentException("OPC UA " + key + " must be a string");
        }
        return text;
    }

    private static int integer(Map<String, Object> config, String key, int fallback) {
        Object value = config.get(key);
        if (value == null) {
            return fallback;
        }
        if (value instanceof Number number) {
            try {
                return new BigDecimal(number.toString()).intValueExact();
            } catch (ArithmeticException failure) {
                throw new IllegalArgumentException(key, failure);
            }
        }
        throw new IllegalArgumentException("OPC UA " + key + " must be a number");
    }

    private static double decimal(Map<?, ?> config, String key, double fallback) {
        Object value = config.get(key);
        if (value == null) {
            return fallback;
        }
        if (value instanceof Number number && Double.isFinite(number.doubleValue())) {
            return number.doubleValue();
        }
        throw new IllegalArgumentException("OPC UA " + key + " must be a number");
    }

    private static Duration duration(Map<String, Object> config, String key, Duration fallback) {
        Object value = config.get(key);
        if (value == null) {
            return fallback;
        }
        if (value instanceof Number number) {
            try {
                return Duration.ofMillis(new BigDecimal(number.toString()).longValueExact());
            } catch (ArithmeticException failure) {
                throw new IllegalArgumentException(key, failure);
            }
        }
        if (value instanceof String text && !text.isBlank()) {
            return DurationStyle.detectAndParse(text.trim());
        }
        throw new IllegalArgumentException("OPC UA " + key + " must be a duration");
    }

    private static <T extends Enum<T>> T enumValue(Class<T> type, String value, String field) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException("OPC UA " + field + " must not be blank");
        }
        String normalized = value.trim().replace('-', '_').toUpperCase(Locale.ROOT);
        return Enum.valueOf(type, normalized);
    }

    private static String clean(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }
}
