package com.voltcanary.common.test;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.springframework.boot.EnvironmentPostProcessor;
import org.springframework.boot.SpringApplication;
import org.springframework.core.Ordered;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.env.MapPropertySource;
import org.springframework.core.env.StandardEnvironment;

/**
 * Keeps tests away from a stack that runs on the developer's machine. The default addresses of
 * the services point to localhost, so a test without its own address would use real data. A test
 * names the database, broker or server it needs in its own properties, which take precedence.
 */
public final class IsolatedTestEnvironment implements EnvironmentPostProcessor, Ordered {

    public static final String INTERNAL_TOKEN = "test-internal-token";

    private static final String SOURCE_NAME = "isolated-test-environment";
    private static final String CLOSED_HOST = "127.0.0.1";
    private static final String CLOSED_PORT = "1";
    private static final String CLOSED_ADDRESS = CLOSED_HOST + ":" + CLOSED_PORT;
    private static final List<String> OWNERS = List.of(
        "AI_AGENT_SERVICE_URI",
        "ALERT_SERVICE_URI",
        "ANALYTICS_SERVICE_URI",
        "DASHBOARD_SERVICE_URI",
        "DEVICE_SERVICE_URI",
        "HSL_CONNECTOR_SERVICE_URI",
        "IDENTITY_SERVICE_URI",
        "INGESTION_SERVICE_URI",
        "ML_SERVICE_URI",
        "SIMULATOR_SERVICE_URI",
        "TELEMETRY_SERVICE_URI",
        "OPENAI_BASE_URL",
        "AI_WIDGET_EMBEDDINGS_BASE_URL",
        "ALERT_NOTIFICATIONS_TELEGRAM_API_BASE_URL",
        "SIMULATOR_INGESTION_URL"
    );

    @Override
    public void postProcessEnvironment(
        ConfigurableEnvironment environment,
        SpringApplication application
    ) {
        var source = new MapPropertySource(SOURCE_NAME, closedAddresses());
        String shell = StandardEnvironment.SYSTEM_ENVIRONMENT_PROPERTY_SOURCE_NAME;
        if (environment.getPropertySources().contains(shell)) {
            environment.getPropertySources().addBefore(shell, source);
        } else {
            environment.getPropertySources().addLast(source);
        }
    }

    @Override
    public int getOrder() {
        return Ordered.HIGHEST_PRECEDENCE;
    }

    private static Map<String, Object> closedAddresses() {
        Map<String, Object> values = new HashMap<>();
        values.put("INTERNAL_SERVICE_TOKEN", INTERNAL_TOKEN);
        values.put("KAFKA_BOOTSTRAP_SERVERS", CLOSED_ADDRESS);
        values.put("INGESTION_MQTT_BROKER_URL", "tcp://" + CLOSED_ADDRESS);
        values.put("SIMULATOR_MQTT_BROKER_URL", "tcp://" + CLOSED_ADDRESS);
        values.put("DASHBOARD_DB_URL", "jdbc:postgresql://" + CLOSED_ADDRESS + "/closed");
        for (String store : List.of("POSTGRES", "TIMESCALE", "REDIS")) {
            values.put(store + "_HOST", CLOSED_HOST);
            values.put(store + "_PORT", CLOSED_PORT);
        }
        OWNERS.forEach(owner -> values.put(owner, "http://" + CLOSED_ADDRESS));
        return values;
    }
}
