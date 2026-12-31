package com.voltcanary.aiagent.devicegroup;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.voltcanary.aiagent.i18n.AssistantMessages;
import com.voltcanary.aiagent.llm.AiResolvedModel;
import com.voltcanary.aiagent.model.ActionExecutionStatus;
import com.voltcanary.aiagent.model.AgentPlan;
import com.voltcanary.aiagent.nativeops.NativeTableWorkflow;
import com.voltcanary.aiagent.orchestration.context.ContextSources;
import com.voltcanary.aiagent.orchestration.contract.AssistantProtocol;
import com.voltcanary.aiagent.orchestration.contract.ContextCompleteness;
import com.voltcanary.aiagent.orchestration.plan.IntentPlans;
import com.voltcanary.aiagent.orchestration.plan.OrchestrationPorts;
import com.voltcanary.aiagent.port.PlanStore;
import com.voltcanary.aiagent.service.AuthorizedPlanningContext;
import com.voltcanary.aiagent.service.PrimaryDomain;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.function.BiConsumer;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;

/** Routes the device list intent to its own workflow and leaves every other intent unchanged. */
@RequiredArgsConstructor
public final class DeviceGroupPrimaryDomain implements PrimaryDomain {

    private static final String REVIEW_CHOICE = "device-group-review";
    private static final String DEVICE_CHOICE = "device";

    private final PrimaryDomain delegate;
    private final DeviceGroupWorkflow groups;
    private final PlanStore reviews;
    private final ObjectMapper mapper;

    @Override
    public String id() {
        return delegate.id();
    }

    @Override
    public JsonNode resultSchema() {
        return delegate.resultSchema();
    }

    @Override
    public Set<String> capabilities(OrchestrationPorts.Session session) {
        return delegate.capabilities(session);
    }

    @Override
    public boolean includesBaseReview(IntentPlans.ModelInput input) {
        return !group(input) && delegate.includesBaseReview(input);
    }

    @Override
    public List<AssistantProtocol.Choice> plannerChoices(
        IntentPlans.ModelInput input,
        OrchestrationPorts.Session session
    ) {
        var choices = new ArrayList<>(delegate.plannerChoices(input, session));
        groups.review(input, session).ifPresent(stored -> {
            if (stored.status().executionStarted()) {
                addCreatedDevices(choices, stored);
            } else {
                choices.add(currentList(stored));
            }
        });
        return List.copyOf(choices);
    }

    @Override
    public AssistantProtocol.LoadedContext read(
        IntentPlans.ModelInput input,
        OrchestrationPorts.Session session
    ) {
        if (!group(input)) {
            return delegate.read(input, session);
        }
        var page = groups.context(input, session);
        return new AssistantProtocol.LoadedContext(
            id(),
            page.snapshotId(),
            page.asOf().toString(),
            ContextCompleteness.COMPLETE,
            null,
            page.data()
        );
    }

    @Override
    public ContextSources.Page load(
        IntentPlans.ModelInput input,
        OrchestrationPorts.Session session,
        JsonNode arguments,
        ContextSources.Position position
    ) {
        if (!group(input)) {
            return delegate.load(input, session, arguments, position);
        }
        if (position != null || !arguments.isObject() || !arguments.isEmpty()) {
            throw IntentPlans.reject("DEVICE_GROUP_CONTEXT_ARGUMENTS_INVALID");
        }
        return groups.context(input, session);
    }

    @Override
    public void validateProposal(IntentPlans.ModelInput input, JsonNode response) {
        if (!group(input)) {
            delegate.validateProposal(input, response);
        }
    }

    @Override
    public OrchestrationPorts.Prepared prepare(
        IntentPlans.ModelInput input,
        AssistantProtocol.Manifest skill,
        AssistantProtocol.Command command,
        OrchestrationPorts.Session session,
        AiResolvedModel selected,
        BiConsumer<AgentPlan, AuthorizedPlanningContext.Prepared> candidateCheck
    ) {
        return group(input)
            ? groups.prepare(input, command, session, selected)
            : delegate.prepare(input, skill, command, session, selected, candidateCheck);
    }

    private AssistantProtocol.Choice currentList(PlanStore.Stored stored) {
        String id = stored.plan().id().toString();
        return new AssistantProtocol.Choice(
            id,
            REVIEW_CHOICE,
            AssistantMessages.DEVICE_GROUP_REVIEW_TITLE.text(),
            mapper
                .createObjectNode()
                .put("reviewId", id)
                .put("reviewStatus", stored.status().name())
                .put("requiredIntent", DeviceGroupSkill.INTENT)
        );
    }

    /** Only devices confirmed by the owner can be bound to a later dashboard or rule. */
    private void addCreatedDevices(
        List<AssistantProtocol.Choice> choices,
        PlanStore.Stored stored
    ) {
        var offered = choices
            .stream()
            .map(AssistantProtocol.Choice::ref)
            .collect(Collectors.toSet());
        for (var row : reviews.actionResults(stored.plan())) {
            if (
                row.status() != ActionExecutionStatus.SUCCESS ||
                row.result().get("deviceId") == null
            ) {
                continue;
            }
            String id = row.result().get("deviceId").toString();
            if (!offered.add(id)) {
                continue;
            }
            String name = stored
                .plan()
                .actions()
                .stream()
                .filter(action -> action.id().equals(row.actionId()))
                .findFirst()
                .orElseThrow()
                .title();
            choices.add(
                new AssistantProtocol.Choice(
                    id,
                    DEVICE_CHOICE,
                    name,
                    mapper
                        .createObjectNode()
                        .put("deviceId", id)
                        .put("selection", "CREATED_FROM_REVIEWED_LIST")
                )
            );
        }
    }

    private static boolean group(IntentPlans.ModelInput input) {
        return input
            .state()
            .step(NativeTableWorkflow.step(input))
            .intentId()
            .equals(DeviceGroupSkill.INTENT);
    }
}
