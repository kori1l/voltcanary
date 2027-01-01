package com.voltcanary.common.web;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.sun.net.httpserver.HttpServer;
import java.io.ByteArrayInputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.web.client.RestClient;

class OwnerReadProtocolTest {

    private static final Duration REQUEST_TIMEOUT = Duration.ofSeconds(5);
    private static final UUID TARGET = UUID.fromString("00000000-0000-0000-0000-000000000001");
    private static final long SCHEMA_REVISION = 1;
    private static final int UNKNOWN_OWNER_HTTP_STATUS = 599;
    private static final int WIRE_RESPONSE_LIMIT_BYTES = 1_048_576;
    private static final int OVERSIZE_PROBE_BYTES = 1;
    private static final int WIRE_ASSERTION_LIMIT_CHARACTERS = 4096;
    private static final byte[] REQUEST = "{}".getBytes(StandardCharsets.UTF_8);
    private final AtomicInteger responseStatus = new AtomicInteger(HttpStatus.OK.value());
    private final AtomicInteger requests = new AtomicInteger();
    private HttpServer server;
    private ConfigurableOwnerReads reads;

    @BeforeEach
    void startOwner() throws Exception {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", exchange -> {
            requests.incrementAndGet();
            exchange.getRequestBody().readAllBytes();
            exchange.getResponseHeaders().set("Location", "/redirected");
            exchange.sendResponseHeaders(responseStatus.get(), REQUEST.length);
            try (var output = exchange.getResponseBody()) {
                output.write(REQUEST);
            }
            exchange.close();
        });
        server.start();
        reads = new ConfigurableOwnerReads(
            RestClient.builder(),
            "http://127.0.0.1:" + server.getAddress().getPort(),
            REQUEST_TIMEOUT
        );
    }

    @AfterEach
    void stopOwner() {
        if (server != null) {
            server.stop(0);
        }
    }

    @Test
    void preservesDistinctUserAndWorkerSourceCaptureNotFoundCodes() {
        responseStatus.set(HttpStatus.NOT_FOUND.value());
        failure("SOURCE_CAPTURE_UNAVAILABLE", client ->
            client.sourceCapture("Bearer user", TARGET, SCHEMA_REVISION, deadline())
        );
        failure("SOURCE_BINDING_UNAVAILABLE", client ->
            client.workerSourceCapture("worker", TARGET, SCHEMA_REVISION, deadline())
        );
    }

    @Test
    void datasetRevisionAndWorkerConflictsRetainSeparateMeaning() {
        responseStatus.set(HttpStatus.CONFLICT.value());
        failure("DATASET_OWNER_UNAVAILABLE", client ->
            client.dataset("Bearer user", TARGET, SCHEMA_REVISION, deadline())
        );
        failure("METADATA_SNAPSHOT_CHANGED", client ->
            client.workerDatasetDescription("worker", TARGET, SCHEMA_REVISION, deadline())
        );
        failure("METADATA_SNAPSHOT_CHANGED", client ->
            client.sourceCapture("Bearer user", TARGET, SCHEMA_REVISION, deadline())
        );
    }

    @Test
    void internalReadinessDoesNotAcquireEvidenceConflictSemantics() {
        responseStatus.set(HttpStatus.CONFLICT.value());
        failure("CAPTURE_OWNER_UNAVAILABLE", client ->
            client.observationReadiness("internal", REQUEST, deadline())
        );
        failure("CAPTURE_READ_CONFLICT", client ->
            client.observations("internal", REQUEST, deadline())
        );
        responseStatus.set(HttpStatus.UNPROCESSABLE_ENTITY.value());
        failure("CAPTURE_OWNER_UNAVAILABLE", client ->
            client.observationReadiness("internal", REQUEST, deadline())
        );
        failure("SOURCE_CAPTURE_UNAVAILABLE", client ->
            client.observations("internal", REQUEST, deadline())
        );
    }

    @Test
    void accountAuthenticationFailureStaysSanitized() {
        responseStatus.set(HttpStatus.UNAUTHORIZED.value());
        failure("ACCOUNT_OWNER_UNAVAILABLE", client ->
            client.accountLifecycle("internal", TARGET, deadline())
        );
        responseStatus.set(HttpStatus.NOT_FOUND.value());
        failure("ACCOUNT_UNAVAILABLE", client ->
            client.accountLifecycle("internal", TARGET, deadline())
        );
    }

    @Test
    void unknownStatusesAndRedirectsUseOwnerFailureWithoutFollowingThem() {
        responseStatus.set(UNKNOWN_OWNER_HTTP_STATUS);
        failure("DATASET_OWNER_UNAVAILABLE", client ->
            client.dataset("Bearer user", TARGET, SCHEMA_REVISION, deadline())
        );
        responseStatus.set(HttpStatus.TEMPORARY_REDIRECT.value());
        int beforeRedirect = requests.get();
        failure("DATASET_OWNER_UNAVAILABLE", client ->
            client.dataset("Bearer user", TARGET, SCHEMA_REVISION, deadline())
        );
        assertEquals(beforeRedirect + 1, requests.get());
        responseStatus.set(HttpStatus.OK.value());
        assertArrayEquals(
            REQUEST,
            reads.dataset("Bearer user", TARGET, SCHEMA_REVISION, deadline())
        );
    }

    @Test
    void authorizationPrefixRemainsCaseSensitiveAndWorkerAssertionIsBounded() {
        failure("OWNER_AUTHENTICATION_REQUIRED", client ->
            client.dataset("bearer user", TARGET, SCHEMA_REVISION, deadline())
        );
        failure("OWNER_AUTHENTICATION_REQUIRED", client ->
            client.workerDatasetDescription(
                "x".repeat(WIRE_ASSERTION_LIMIT_CHARACTERS + 1),
                TARGET,
                SCHEMA_REVISION,
                deadline()
            )
        );
    }

    @Test
    void boundedStreamRetainsOneOversizeProbeAndChecksExpiredDeadline() throws Exception {
        var payload = new byte[WIRE_RESPONSE_LIMIT_BYTES + OVERSIZE_PROBE_BYTES];
        assertEquals(
            payload.length,
            ConfigurableOwnerReads.readBounded(new ByteArrayInputStream(payload), deadline()).length
        );
        var expired = assertThrows(ConfigurableOwnerReads.Failure.class, () ->
            ConfigurableOwnerReads.readBounded(new ByteArrayInputStream(REQUEST), System.nanoTime())
        );
        assertEquals("OWNER_SNAPSHOT_EXPIRED", expired.code().name());
    }

    private void failure(String expectedCode, Consumer<ConfigurableOwnerReads> operation) {
        var failure = assertThrows(ConfigurableOwnerReads.Failure.class, () ->
            operation.accept(reads)
        );
        assertEquals(expectedCode, failure.code().name());
        assertEquals(expectedCode, failure.getMessage());
    }

    private static long deadline() {
        return System.nanoTime() + REQUEST_TIMEOUT.toNanos();
    }
}
