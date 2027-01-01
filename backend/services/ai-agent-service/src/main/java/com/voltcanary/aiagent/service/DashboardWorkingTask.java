package com.voltcanary.aiagent.service;

import com.voltcanary.aiagent.domain.AiAgentFailure;
import com.voltcanary.aiagent.domain.DashboardTaskLimits;
import com.voltcanary.aiagent.domain.DashboardTaskState;
import com.voltcanary.aiagent.domain.DashboardTurn;
import com.voltcanary.aiagent.dto.PlanResponse;
import com.voltcanary.aiagent.port.DashboardTasks;
import java.util.Map;
import java.util.UUID;

/** Values the user confirmed during one accepted turn; each is stored before the model is called again. */
final class DashboardWorkingTask {

    private final DashboardTasks tasks;
    private DashboardTaskState state;

    DashboardWorkingTask(DashboardTasks tasks, DashboardTaskState accepted) {
        this.tasks = tasks;
        state = accepted;
    }

    DashboardTaskState state() {
        return state;
    }

    void confirmName(String name, DashboardTaskState.Provenance provenance) {
        store(state.confirmName(name, provenance));
    }

    private void store(DashboardTaskState next) {
        tasks.checkpoint(next);
        state = next;
    }

    void confirmSelectedSource(Map<String, Object> input) {
        if (
            !Boolean.TRUE.equals(input.get("sourceSelectionReply")) ||
            !(input.get("sourceId") instanceof String selectedSource)
        ) {
            return;
        }
        UUID sourceDevice = null;
        var devices = state.selection().deviceIds();
        if (input.get("sourceDeviceId") instanceof String selectedDevice) {
            sourceDevice = UUID.fromString(selectedDevice);
        } else if (devices.size() == DashboardTaskLimits.SINGLE_SELECTED_DEVICE) {
            sourceDevice = devices.getFirst();
        }
        store(state.confirmSource(selectedSource, sourceDevice));
    }

    /** The values of the restored review replace the working ones; its name must match an explicit one. */
    void restore(PlanResponse result, String explicit) {
        if (result.restoredFromReviewId() == null) {
            return;
        }
        var snapshot = tasks
            .review(state.userId(), state.accountId(), result.restoredFromReviewId())
            .map(DashboardTurn::outcome)
            .orElse(null);
        var parameters = result.actions().getFirst().parameters();
        @SuppressWarnings("unchecked")
        var intent = (Map<String, Object>) parameters.get("prepareIntent");
        @SuppressWarnings("unchecked")
        var definition = (Map<String, Object>) parameters.get("definition");
        if (explicit != null && !explicit.equals(definition.get("name"))) {
            throw AiAgentFailure.RESTORED_NAME_CONFLICT.because(
                "Stored restore conflicts with the explicit dashboard name"
            );
        }
        var selection =
            snapshot != null
                ? snapshot.selection()
                : DashboardTaskContext.selection(intent == null ? Map.of() : intent);
        state = state.restoreTo(snapshot, String.valueOf(definition.get("name")), selection);
    }
}
