package com.voltcanary.aiagent.service;

import com.voltcanary.aiagent.model.AgentTool;
import com.voltcanary.aiagent.orchestration.contract.AssistantProtocol;
import com.voltcanary.aiagent.orchestration.plan.DeviceReviewBlocked;
import com.voltcanary.aiagent.orchestration.plan.DeviceReviewBlocked.Reason;
import com.voltcanary.aiagent.orchestration.plan.IntentPlans.ModelInput;
import com.voltcanary.aiagent.orchestration.plan.OrchestrationPorts.Session;
import com.voltcanary.aiagent.port.PlanStore;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/** Checks the owner registry before a device or source review can be persisted. */
public record PrimaryDeviceReviewGuard(AuthorizedPlanningContext authority, PlanStore reviews) {
    private static final String DEVICE_ID_FIELD = "deviceId";

    Optional<HslReviewTarget> checkDevice(
        ModelInput input,
        String step,
        Map<String, Object> proposal,
        Map<String, Object> device,
        Session session
    ) {
        boolean connectsHsl = input
            .state()
            .steps()
            .stream()
            .anyMatch(
                candidate ->
                    AgentTool.CREATE_DATA_SOURCE.name().equals(candidate.intentId()) &&
                    candidate.dependsOn().contains(step)
            );
        boolean suppliesHsl =
            proposal.get(HslReviewTarget.CREATE_MODE_FIELD) != null ||
            proposal.get(HslReviewTarget.CREATE_KEY_FIELD) != null;
        if (connectsHsl || suppliesHsl) {
            var target = HslReviewTarget.from(
                proposal,
                HslReviewTarget.CREATE_MODE_FIELD,
                HslReviewTarget.CREATE_KEY_FIELD
            )
                .filter(value -> value.suppliedIn(input.currentMessage().text()))
                .orElseThrow(() ->
                    new DeviceReviewBlocked(Reason.HSL_IDENTITY_REQUIRED, List.of())
                );
            requireNoMatch(authority.existingDevices(target, session.authorization()));
            return Optional.of(target);
        }
        requireNoMatch(
            authority.existingDevices(
                (String) device.get("name"),
                (String) device.get("type"),
                session.authorization()
            )
        );
        return Optional.empty();
    }

    void checkSource(ModelInput input, String step, Map<String, Object> proposal, Session session) {
        var target = HslReviewTarget.from(
            proposal,
            HslReviewTarget.SOURCE_MODE_FIELD,
            HslReviewTarget.SOURCE_KEY_FIELD
        ).orElseThrow(() -> new DeviceReviewBlocked(Reason.HSL_IDENTITY_REQUIRED, List.of()));
        var parentTarget = input
            .state()
            .step(step)
            .inputs()
            .stream()
            .filter(binding -> DEVICE_ID_FIELD.equals(binding.field()))
            .map(AssistantProtocol.Input::binding)
            .filter(AssistantProtocol.BindingStepOutput.class::isInstance)
            .map(AssistantProtocol.BindingStepOutput.class::cast)
            .map(binding -> input.state().reviews().get(binding.stepId()))
            .filter(Objects::nonNull)
            .findFirst()
            .flatMap(review ->
                HslReviewTarget.from(
                    reviews.context(review.reviewId(), session.owner()),
                    HslReviewTarget.CREATE_MODE_FIELD,
                    HslReviewTarget.CREATE_KEY_FIELD
                )
            );
        if (parentTarget.isPresent() && !parentTarget.get().equals(target)) {
            throw new DeviceReviewBlocked(Reason.HSL_IDENTITY_CHANGED, List.of());
        }
        requireNoMatch(authority.existingDevices(target, session.authorization()));
    }

    private static void requireNoMatch(List<AssistantProtocol.ExistingDevice> matches) {
        if (!matches.isEmpty()) {
            throw new DeviceReviewBlocked(
                matches.size() == 1 ? Reason.EXISTING_DEVICE : Reason.AMBIGUOUS_DEVICE,
                matches
            );
        }
    }
}
