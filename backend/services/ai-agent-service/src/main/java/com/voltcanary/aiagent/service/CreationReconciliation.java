package com.voltcanary.aiagent.service;

import com.voltcanary.aiagent.dto.ActionExecutionResponse;
import com.voltcanary.aiagent.model.ActionExecutionStatus;
import com.voltcanary.aiagent.model.AgentAction;
import com.voltcanary.aiagent.model.AgentTool;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/**
 * Only owning APIs with durable, atomic receipts can be replayed after an uncertain response. The
 * actions on alerts and rules are safe as well: the owner keeps the first state or checks the version.
 */
@Component
@RequiredArgsConstructor
public class CreationReconciliation {

    private final ToolExecutor executor;

    public boolean supports(AgentAction action) {
        return (
            action.tool() == AgentTool.UPDATE_VEHICLE_MONITORING ||
            action.tool() == AgentTool.CREATE_DEVICE ||
            action.tool() == AgentTool.CREATE_DEMO_DEVICE ||
            action.tool() == AgentTool.CREATE_ALERT_RULE ||
            action.tool() == AgentTool.UPDATE_ALERT_RULE ||
            action.tool() == AgentTool.ACKNOWLEDGE_ALERT ||
            action.tool() == AgentTool.RESOLVE_ALERT ||
            action.tool() == AgentTool.CREATE_NATIVE_TABLE ||
            action.tool() == AgentTool.APPLY_SOURCE_MAPPING ||
            action.tool() == AgentTool.CREATE_DASHBOARD ||
            action.tool() == AgentTool.UPDATE_DASHBOARD_DRAFT ||
            (action.tool() == AgentTool.CREATE_DATA_SOURCE &&
                HslReviewTarget.PROVIDER.equals(action.parameters().get("provider")))
        );
    }

    /** Retries one group row under its original key. An uncertain row reads its receipt first. */
    ActionExecutionResponse resumeRow(
        AgentAction action,
        ActionExecutionStatus recorded,
        String authorization,
        UUID user,
        String stableKey
    ) {
        return DeviceGroup.uncertain(recorded)
            ? executor.resumeDevice(action, authorization, new LinkedHashMap<>(), stableKey)
            : executor.execute(action, authorization, user, new LinkedHashMap<>(), stableKey);
    }

    public ActionExecutionResponse reconcile(
        AgentAction action,
        String authorization,
        UUID user,
        Map<String, Object> outputs,
        String stableKey
    ) {
        return reconcile(action, authorization, user, outputs, stableKey, false);
    }

    public ActionExecutionResponse reconcile(
        AgentAction action,
        String authorization,
        UUID user,
        Map<String, Object> outputs,
        String stableKey,
        boolean inspectOnly
    ) {
        if (!supports(action)) {
            throw new IllegalArgumentException("This owning API has no creation receipt");
        }
        if (action.tool() == AgentTool.UPDATE_VEHICLE_MONITORING) {
            return executor.reconcile(action, authorization, outputs, stableKey);
        }
        if (action.tool() == AgentTool.APPLY_SOURCE_MAPPING) {
            return executor.reconcile(action, authorization, outputs, stableKey);
        }
        if (inspectOnly && action.tool() == AgentTool.CREATE_NATIVE_TABLE) {
            return executor.inspectNativeOutcome(action, authorization, outputs);
        }
        if (inspectOnly) {
            throw new IllegalArgumentException("Read-only recovery is unavailable for this action");
        }
        return action.tool() == AgentTool.CREATE_DASHBOARD ||
            action.tool() == AgentTool.UPDATE_DASHBOARD_DRAFT ||
            action.tool() == AgentTool.CREATE_NATIVE_TABLE
            ? executor.reconcile(action, authorization, outputs, stableKey)
            : executor.execute(action, authorization, user, outputs, stableKey);
    }
}
