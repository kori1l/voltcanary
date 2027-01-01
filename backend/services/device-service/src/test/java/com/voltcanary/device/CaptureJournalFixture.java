package com.voltcanary.device;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.sun.net.httpserver.HttpServer;
import com.voltcanary.common.test.IsolatedTestEnvironment;
import com.voltcanary.vcl.VclJournalCoverage;
import com.voltcanary.vcl.VclJournalState;
import com.voltcanary.vcl.VclJournalTimeProvenance;
import com.voltcanary.vcl.VclObservationPage;
import com.voltcanary.vcl.VclObservationProfile;
import com.voltcanary.vcl.VclObservationRead;
import com.voltcanary.vcl.VclObservationReadiness;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import java.util.function.Function;

/** Controlled internal dependency. Real generation SQL/HTTP behavior is verified in telemetry-service. */
final class CaptureJournalFixture {

    static final ObjectMapper MAPPER = new ObjectMapper()
        .findAndRegisterModules()
        .disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS);
    static final AtomicInteger READS = new AtomicInteger();
    static final AtomicReference<Runnable> AFTER_READ = new AtomicReference<>();
    static volatile Consumer<ObjectNode> mutate;
    static volatile int status = 200;
    static volatile VclJournalState state = VclJournalState.READY;
    static volatile Function<VclObservationRead, VclObservationPage> page;
    static final HttpServer SERVER;

    static {
        try {
            SERVER = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
            SERVER.createContext("/", exchange -> {
                READS.incrementAndGet();
                String path = exchange.getRequestURI().getPath();
                boolean coverage =
                    path.startsWith("/internal/observations/source-coverage/") &&
                    path.endsWith("/read");
                if (
                    !(
                        path.equals("/internal/observations/binding-readiness") ||
                        path.equals("/internal/observations/read") ||
                        coverage
                    ) ||
                    !exchange.getRequestMethod().equals("POST") ||
                    !IsolatedTestEnvironment.INTERNAL_TOKEN.equals(
                        exchange.getRequestHeaders().getFirst("X-Internal-Service-Token")
                    )
                ) {
                    exchange.sendResponseHeaders(401, -1);
                    exchange.close();
                    return;
                }
                ObjectNode value;
                if (path.equals("/internal/observations/read")) {
                    var request = VclObservationRead.parse(
                        exchange.getRequestBody().readAllBytes()
                    );
                    value = MAPPER.valueToTree(page.apply(request));
                } else if (coverage) {
                    var pin = VclObservationReadiness.parsePin(
                        exchange.getRequestBody().readAllBytes()
                    );
                    value = MAPPER.createObjectNode()
                        .put("proofId", path.split("/")[4])
                        .put("snapshotId", pin.snapshotId().toString())
                        .put("coverage", "UNKNOWN")
                        .put("reason", "PROOF_UNAVAILABLE")
                        .putNull("inputGeneration")
                        .putNull("requiredCheckpoint")
                        .putNull("evidence");
                } else {
                    var pin = VclObservationReadiness.parsePin(
                        exchange.getRequestBody().readAllBytes()
                    );
                    var readiness =
                        state == VclJournalState.READY
                            ? new VclObservationReadiness(
                                  pin,
                                  VclObservationProfile.VERSION,
                                  state,
                                  UUID.randomUUID(),
                                  "0",
                                  "1",
                                  Instant.now().minusSeconds(1).truncatedTo(ChronoUnit.MICROS),
                                  true,
                                  false,
                                  false,
                                  VclJournalCoverage.UNKNOWN,
                                  VclJournalCoverage.UNKNOWN,
                                  VclJournalTimeProvenance.UNQUALIFIED,
                                  null
                              )
                            : VclObservationReadiness.absent(pin, state);
                    value = MAPPER.valueToTree(readiness);
                }
                var change = mutate;
                if (change != null) {
                    change.accept(value);
                }
                Runnable after = AFTER_READ.getAndSet(null);
                if (after != null) {
                    after.run();
                }
                byte[] bytes =
                    status == 200
                        ? MAPPER.writeValueAsBytes(value)
                        : "private capture owner detail".getBytes(StandardCharsets.UTF_8);
                exchange.getResponseHeaders().set("Location", "/redirected");
                exchange.sendResponseHeaders(status, bytes.length);
                try (var output = exchange.getResponseBody()) {
                    output.write(bytes);
                }
            });
            SERVER.start();
        } catch (IOException failure) {
            throw new ExceptionInInitializerError(failure);
        }
    }

    static void reset() {
        mutate = null;
        status = 200;
        state = VclJournalState.READY;
        page = null;
        AFTER_READ.set(null);
    }

    private CaptureJournalFixture() {}
}
