package com.voltcanary.telemetry.service;

import com.voltcanary.common.business.failure.ApplicationFailure;
import com.voltcanary.telemetry.domain.EnergyReadPolicy;
import com.voltcanary.telemetry.domain.TelemetryFailure;

/** Ends an energy read that exceeds its time budget. */
record EnergyReadDeadline(long nanoTime) {
    static EnergyReadDeadline start() {
        return new EnergyReadDeadline(
            System.nanoTime() + EnergyReadPolicy.OWNER_READ_BUDGET.toNanos()
        );
    }

    void check() {
        if (System.nanoTime() >= nanoTime) {
            throw new ApplicationFailure(
                TelemetryFailure.ENERGY_READ_BUDGET_EXCEEDED,
                "Energy full-scope read exceeded its budget"
            );
        }
    }
}
