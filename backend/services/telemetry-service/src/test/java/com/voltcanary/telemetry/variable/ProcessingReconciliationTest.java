package com.voltcanary.telemetry.variable;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

import com.sun.net.httpserver.HttpServer;
import com.voltcanary.common.web.JacksonRestClients;
import com.voltcanary.telemetry.config.VariableProcessingProperties;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

class ProcessingReconciliationTest {

    private static final long WAIT_SECONDS = 10;
    private static final long PAGE_CURSOR = 7;

    private final ProcessingBundles bundles = mock(ProcessingBundles.class);
    private JdbcTemplate jdbc;
    private ProcessingReconciliation reconciliation;
    private HttpServer devices;
    private volatile Runnable duringRequest = () -> {};

    @BeforeEach
    void start() throws Exception {
        var database = new JdbcDataSource();
        database.setURL("jdbc:h2:mem:" + UUID.randomUUID() + ";DB_CLOSE_DELAY=-1;LOCK_TIMEOUT=500");
        jdbc = new JdbcTemplate(database);
        jdbc.execute(
            "create table variable_processing_cursor(id int primary key, cursor_value bigint not null)"
        );
        jdbc.update("insert into variable_processing_cursor values(1,0)");
        devices = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        devices.setExecutor(Executors.newCachedThreadPool());
        devices.createContext("/internal/source-processing-bundles", exchange -> {
            boolean first = exchange.getRequestURI().getQuery().contains("after=0");
            duringRequest.run();
            byte[] body = (
                first ? "[{\"cursor\":" + PAGE_CURSOR + ",\"bundle\":null}]" : "[]"
            ).getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, body.length);
            exchange.getResponseBody().write(body);
            exchange.close();
        });
        devices.start();
        var properties = new VariableProcessingProperties();
        properties.setEnabled(true);
        properties.setInternalServiceToken("token");
        properties.setDeviceServiceBaseUrl("http://127.0.0.1:" + devices.getAddress().getPort());
        reconciliation = new ProcessingReconciliation(
            bundles,
            properties,
            new ProcessingCursorStore(jdbc),
            new TransactionTemplate(new DataSourceTransactionManager(database)),
            JacksonRestClients.builder()
        );
    }

    @AfterEach
    void stop() {
        devices.stop(0);
    }

    @Test
    void cursorRowIsFreeWhileTheDeviceServiceAnswers() {
        duringRequest = () ->
            assertThat(
                jdbc.update("update variable_processing_cursor set cursor_value=cursor_value")
            ).isEqualTo(1);
        reconciliation.reconcile();
        verify(bundles).apply(any());
        assertThat(cursor()).isEqualTo(PAGE_CURSOR);
    }

    @Test
    void parallelWorkersApplyOnePageOnce() throws Exception {
        var bothFetched = new CyclicBarrier(2);
        duringRequest = () -> {
            try {
                bothFetched.await(2, TimeUnit.SECONDS);
            } catch (Exception alone) {
                throw new IllegalStateException(alone);
            }
        };
        var first = CompletableFuture.runAsync(reconciliation::reconcile);
        var second = CompletableFuture.runAsync(reconciliation::reconcile);
        CompletableFuture.allOf(first, second).get(WAIT_SECONDS, TimeUnit.SECONDS);
        verify(bundles, times(1)).apply(any());
        assertThat(cursor()).isEqualTo(PAGE_CURSOR);
    }

    @Test
    void pageOfAnOvertakenCursorIsNotApplied() {
        duringRequest = () -> jdbc.update("update variable_processing_cursor set cursor_value=9");
        reconciliation.reconcile();
        verifyNoInteractions(bundles);
        assertThat(cursor()).isEqualTo(9);
    }

    @Test
    void failedPageKeepsTheCursorForTheNextRun() {
        doThrow(new IllegalStateException("storage")).when(bundles).apply(any());
        reconciliation.reconcile();
        assertThat(cursor()).isZero();
        assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isFalse();
    }

    private long cursor() {
        return jdbc.queryForObject(
            "select cursor_value from variable_processing_cursor where id=1",
            Long.class
        );
    }
}
