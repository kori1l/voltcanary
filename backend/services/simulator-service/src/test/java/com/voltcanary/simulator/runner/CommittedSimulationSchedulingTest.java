package com.voltcanary.simulator.runner;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.transaction.support.TransactionTemplate;

class CommittedSimulationSchedulingTest {

    private final DriverManagerDataSource source = new DriverManagerDataSource(
        "jdbc:h2:mem:" + UUID.randomUUID() + ";DB_CLOSE_DELAY=-1",
        "sa",
        ""
    );
    private final JdbcTemplate jdbc = new JdbcTemplate(source);
    private final TransactionTemplate transactions = new TransactionTemplate(
        new DataSourceTransactionManager(source)
    );

    @Test
    void firstTickSeesCommittedRunAndPublishedRuntimeOwnership() throws Exception {
        jdbc.execute("create table runs(id uuid primary key)");
        var executor = Executors.newSingleThreadScheduledExecutor();
        var runner = new SimulationRunner(executor);
        var registry = new RunningSimulationRegistry();
        var scheduling = new CommittedSimulationScheduling(runner, registry);
        UUID device = UUID.randomUUID(),
            run = UUID.randomUUID();
        var arrived = new CountDownLatch(1);
        var visible = new AtomicBoolean();
        var failure = new AtomicReference<RuntimeException>();
        try {
            transactions.executeWithoutResult(status -> {
                jdbc.update("insert into runs values (?)", run);
                scheduling.afterCommit(
                    device,
                    run,
                    () -> {
                        visible.set(
                            registry.isRunning(device) &&
                                jdbc.queryForObject(
                                    "select count(*) from runs where id=?",
                                    Integer.class,
                                    run
                                ) == 1
                        );
                        arrived.countDown();
                    },
                    60,
                    false,
                    failure::set
                );
                assertThat(registry.activeCount()).isZero();
                assertThat(arrived.getCount()).isEqualTo(1);
            });
            assertThat(arrived.await(5, TimeUnit.SECONDS)).isTrue();
            assertThat(visible).isTrue();
            assertThat(failure.get()).isNull();
        } finally {
            registry.shutdown();
            runner.shutdown();
        }
        assertThat(executor.isShutdown()).isTrue();
        assertThat(registry.activeCount()).isZero();
    }

    @Test
    void rollbackDoesNotScheduleOrPublishAnInMemoryRun() {
        var runner = mock(SimulationRunner.class);
        var registry = new RunningSimulationRegistry();
        transactions.executeWithoutResult(status -> {
            new CommittedSimulationScheduling(runner, registry).afterCommit(
                UUID.randomUUID(),
                UUID.randomUUID(),
                () -> {},
                1,
                false,
                failure -> {
                    throw new AssertionError(failure);
                }
            );
            status.setRollbackOnly();
        });
        verifyNoInteractions(runner);
        assertThat(registry.activeCount()).isZero();
    }

    @Test
    void schedulingFailureHasAnExplicitCommittedFailureOutcome() {
        var runner = mock(SimulationRunner.class);
        when(runner.schedule(any(), any(), anyLong())).thenThrow(
            new RejectedExecutionException("closed")
        );
        var registry = new RunningSimulationRegistry();
        var failure = new AtomicReference<RuntimeException>();
        transactions.executeWithoutResult(status ->
            new CommittedSimulationScheduling(runner, registry).afterCommit(
                UUID.randomUUID(),
                UUID.randomUUID(),
                () -> {},
                1,
                false,
                failure::set
            )
        );
        assertThat(failure.get()).isInstanceOf(RejectedExecutionException.class);
        assertThat(registry.activeCount()).isZero();
    }
}
