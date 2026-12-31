package com.voltcanary.simulator.runner;

import com.voltcanary.common.web.Commercial;
import com.voltcanary.common.web.CommercialClient;
import com.voltcanary.common.web.UsageDenied;
import com.voltcanary.simulator.domain.SimulationRun;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

/** The only place that asks the usage authority about simulator runs. */
@Component
@RequiredArgsConstructor
@Slf4j
public class SimulatorUsage {

    private final CommercialClient commercial;

    /** Takes a slot for the run. For a run that already has one it checks that the slot is valid. */
    public void require(UUID accountId, UUID runId) throws UsageDenied {
        commercial.require(Commercial.Request.one(accountId, runId, Commercial.Meter.SIMULATOR));
    }

    /** Returns the reason for every run that must stop. Runs with a valid slot are left out. */
    public Map<UUID, Commercial.Reason> refusals(Collection<SimulationRun> runs) {
        Map<UUID, Commercial.Reason> refusals = new LinkedHashMap<>();
        commercial
            .reserveSimulatorRuns(
                runs
                    .stream()
                    .map(run -> new CommercialClient.SimulatorRun(run.getAccountId(), run.getId()))
                    .toList()
            )
            .forEach((runId, decision) -> {
                if (!decision.allowed()) {
                    refusals.put(runId, decision.reason());
                }
            });
        return refusals;
    }

    public void release(UUID accountId, UUID runId) {
        try {
            commercial.settle(
                new Commercial.Settlement(
                    accountId,
                    runId,
                    Commercial.Outcome.SUCCESS,
                    null,
                    null,
                    null
                )
            );
        } catch (UsageDenied unavailable) {
            // An unreachable authority holds the slot until its finite deadline.
            log.warn(
                "simulatorSlotNotReleased runId={} reason={}",
                runId,
                unavailable.decision().reason()
            );
        }
    }
}
