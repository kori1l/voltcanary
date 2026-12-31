package com.voltcanary.common.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.http.HttpStatus;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;
import org.springframework.web.server.ResponseStatusException;

class OrganizationAuditReaderTest {

    private static final Duration SHORT_TIMEOUT = Duration.ofMillis(200);
    private static final Duration NORMAL_TIMEOUT = Duration.ofSeconds(5);
    private static final long SERVER_HOLD_SECONDS = 5;

    private final UUID workspace = UUID.randomUUID();
    private final UUID account = UUID.randomUUID();
    private final OrganizationAudit audit = mock(OrganizationAudit.class);
    private final CountDownLatch release = new CountDownLatch(1);
    private HttpServer server;

    @BeforeEach
    void selectWorkspace() throws Exception {
        var request = new MockHttpServletRequest();
        request.addHeader(OrganizationSelection.HEADER, workspace.toString());
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
    }

    @AfterEach
    void clear() {
        release.countDown();
        server.stop(0);
        RequestContextHolder.resetRequestAttributes();
    }

    @Test
    void returnsTheAuditOfTheConfirmedAccount() {
        answer(HttpStatus.OK);
        when(audit.recent(workspace, account)).thenReturn(List.of());
        assertThat(reader(NORMAL_TIMEOUT).recent("Bearer token")).isEmpty();
    }

    @ParameterizedTest
    @CsvSource({
        "UNAUTHORIZED,FORBIDDEN",
        "FORBIDDEN,FORBIDDEN",
        "NOT_FOUND,FORBIDDEN",
        "TOO_MANY_REQUESTS,SERVICE_UNAVAILABLE",
        "INTERNAL_SERVER_ERROR,SERVICE_UNAVAILABLE",
    })
    void onlyARealRefusalIsReportedAsForbidden(HttpStatus owner, HttpStatus expected) {
        answer(owner);
        assertStatus(NORMAL_TIMEOUT, expected);
    }

    @Test
    void aSilentOwnerIsUnavailableWithinTheTimeLimit() {
        server.createContext("/", exchange -> {
            try {
                release.await(SERVER_HOLD_SECONDS, TimeUnit.SECONDS);
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
            }
            exchange.close();
        });
        server.start();
        assertStatus(SHORT_TIMEOUT, HttpStatus.SERVICE_UNAVAILABLE);
    }

    private void assertStatus(Duration timeout, HttpStatus expected) {
        assertThatThrownBy(() -> reader(timeout).recent("Bearer token")).isInstanceOfSatisfying(
            ResponseStatusException.class,
            failure -> assertThat(failure.getStatusCode()).isEqualTo(expected)
        );
    }

    private void answer(HttpStatus status) {
        byte[] body = ("\"" + account + "\"").getBytes(StandardCharsets.UTF_8);
        server.createContext("/", exchange -> {
            exchange.getResponseHeaders().set("Content-Type", "application/json");
            exchange.sendResponseHeaders(status.value(), body.length);
            exchange.getResponseBody().write(body);
            exchange.close();
        });
        server.start();
    }

    private OrganizationAuditReader reader(Duration timeout) {
        return new OrganizationAuditReader(
            audit,
            "http://127.0.0.1:" + server.getAddress().getPort(),
            timeout
        );
    }
}
