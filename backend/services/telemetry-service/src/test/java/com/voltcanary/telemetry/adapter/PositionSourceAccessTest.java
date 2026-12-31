package com.voltcanary.telemetry.adapter;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.sun.net.httpserver.HttpServer;
import com.voltcanary.common.business.failure.ApplicationFailure;
import com.voltcanary.common.web.JacksonRestClients;
import com.voltcanary.telemetry.config.TelemetryAuthorizationProperties;
import com.voltcanary.telemetry.domain.TelemetryFailure;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class PositionSourceAccessTest {

    private static final UUID BUS = UUID.randomUUID();
    private static final UUID TRAM = UUID.randomUUID();
    private static final Map<UUID, String> SOURCES = Map.of(BUS, "gps-a", TRAM, "gps-b");

    private final List<String> requests = new CopyOnWriteArrayList<>();
    private volatile int status = 200;
    private volatile String answer = "[]";
    private HttpServer devices;
    private PositionSourceAccess access;

    @BeforeEach
    void start() throws Exception {
        devices = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        devices.createContext("/", exchange -> {
            requests.add(
                String.join(
                    " ",
                    exchange.getRequestMethod(),
                    exchange.getRequestURI().getPath(),
                    exchange.getRequestHeaders().getFirst("X-Internal-Service-Token"),
                    new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8)
                )
            );
            byte[] body = answer.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(status, body.length);
            exchange.getResponseBody().write(body);
            exchange.close();
        });
        devices.start();
        var properties = new TelemetryAuthorizationProperties();
        properties.setDeviceServiceBaseUrl("http://127.0.0.1:" + devices.getAddress().getPort());
        properties.setInternalServiceToken("token");
        access = new PositionSourceAccess(properties, JacksonRestClients.builder());
    }

    @AfterEach
    void stop() {
        devices.stop(0);
    }

    @Test
    void confirmsAllDevicesWithOneRequest() {
        answer = "[" + found(BUS, "gps-a") + "," + found(TRAM, "gps-b") + "]";
        assertThatCode(() -> access.requireAll(SOURCES)).doesNotThrowAnyException();
        assertThat(requests).hasSize(1);
        assertThat(requests.getFirst())
            .startsWith("POST /internal/devices/position-sources token {\"targets\":[")
            .contains("{\"deviceId\":\"" + BUS + "\",\"sourceId\":\"gps-a\"}")
            .contains("{\"deviceId\":\"" + TRAM + "\",\"sourceId\":\"gps-b\"}");
    }

    @Test
    void deniesTheFleetWhenOneTargetIsLeftOutOrDiffers() {
        answer = "[" + found(BUS, "gps-a") + "]";
        assertFailure(TelemetryFailure.POSITION_SOURCE_FOREIGN);
        answer = "[" + found(BUS, "gps-a") + "," + found(TRAM, "gps-other") + "]";
        assertFailure(TelemetryFailure.POSITION_SOURCE_FOREIGN);
        status = 403;
        assertFailure(TelemetryFailure.POSITION_SOURCE_FOREIGN);
    }

    @Test
    void reportsAnUnavailableDeviceService() {
        status = 503;
        assertFailure(TelemetryFailure.POSITION_SOURCE_AUTHORIZATION_UNAVAILABLE);
    }

    @Test
    void rejectsABlankSourceBeforeTheRequest() {
        assertThatThrownBy(() -> access.requireAll(Map.of(BUS, " "))).isInstanceOfSatisfying(
            ApplicationFailure.class,
            failure ->
                assertThat(failure.code()).isEqualTo(TelemetryFailure.POSITION_SOURCE_REQUIRED)
        );
        assertThat(requests).isEmpty();
    }

    private void assertFailure(TelemetryFailure expected) {
        assertThatThrownBy(() -> access.requireAll(SOURCES)).isInstanceOfSatisfying(
            ApplicationFailure.class,
            failure -> assertThat(failure.code()).isEqualTo(expected)
        );
    }

    private static String found(UUID device, String source) {
        return """
        {"deviceId":"%s","source":{"deviceId":"%s","sourceId":"%s"}}""".formatted(
            device,
            device,
            source
        );
    }
}
