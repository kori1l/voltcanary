package com.voltcanary.simulator.runner;

import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ScheduledFuture;
import java.util.function.Consumer;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/** Starts runtime work only after the run is durable, and publishes ownership before its first tick. */
final class CommittedSimulationScheduling {

    private final SimulationRunner runner;
    private final RunningSimulationRegistry registry;

    CommittedSimulationScheduling(SimulationRunner runner, RunningSimulationRegistry registry) {
        this.runner = runner;
        this.registry = registry;
    }

    void afterCommit(
        UUID device,
        UUID run,
        Runnable tick,
        long interval,
        boolean vehicle,
        Consumer<RuntimeException> failed
    ) {
        if (!TransactionSynchronizationManager.isActualTransactionActive()) {
            throw new IllegalStateException("Simulation scheduling requires the run transaction");
        }
        TransactionSynchronizationManager.registerSynchronization(
            new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    activate(device, run, tick, interval, vehicle, failed);
                }
            }
        );
    }

    private void activate(
        UUID device,
        UUID run,
        Runnable tick,
        long interval,
        boolean vehicle,
        Consumer<RuntimeException> failed
    ) {
        var registered = new CompletableFuture<Void>();
        ScheduledFuture<?> future = null;
        try {
            Runnable ownedTick = () -> {
                registered.join();
                tick.run();
            };
            future = vehicle
                ? runner.scheduleVehicle(run, ownedTick, interval)
                : runner.schedule(run, ownedTick, interval);
            if (!registry.putIfAbsent(device, future)) {
                throw new IllegalStateException(
                    "This replica already owns a simulation for the device"
                );
            }
            registered.complete(null);
        } catch (RuntimeException failure) {
            if (future != null) future.cancel(false);
            registered.completeExceptionally(failure);
            failed.accept(failure);
        }
    }
}
