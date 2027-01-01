package com.voltcanary.aiagent.controller;

import com.fasterxml.jackson.databind.JsonNode;
import com.voltcanary.aiagent.orchestration.collaboration.CollaborationStore;
import com.voltcanary.aiagent.orchestration.collaboration.Consultations;
import com.voltcanary.aiagent.orchestration.collaboration.RequirementAnswers;
import com.voltcanary.aiagent.orchestration.collaboration.Requirements;
import com.voltcanary.aiagent.orchestration.plan.IntentPlanStore;
import com.voltcanary.aiagent.security.JwtIdentityService;
import com.voltcanary.aiagent.service.AuthorizedPlanningContext;
import com.voltcanary.aiagent.service.PrimaryAssistant;
import com.voltcanary.common.business.failure.FailureKind;
import com.voltcanary.common.web.ApplicationFailureHandler;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/ai-agent/plans/{planId}")
@RequiredArgsConstructor
public final class AssistantRequirementsController {

    private final CollaborationStore collaboration;
    private final IntentPlanStore plans;
    private final JwtIdentityService identity;
    private final AuthorizedPlanningContext contexts;
    private final PrimaryAssistant assistant;
    private final RequirementAnswers answers;

    public record Cancellation(Long expectedTaskRevision, String requestKey) {}

    public record ConsultationStatus(
        UUID id,
        Consultations.Status status,
        long revision,
        int exchanges,
        List<UUID> children
    ) {}

    @GetMapping("/requirements")
    public Requirements.Snapshot inspect(
        @RequestHeader(value = "Authorization", required = false) String authorization,
        @PathVariable("planId") UUID planId
    ) {
        return collaboration.read(scope(authorization), planId).requirements();
    }

    @PostMapping("/requirements/answers")
    public Requirements.Snapshot answer(
        @RequestHeader(value = "Authorization", required = false) String authorization,
        @PathVariable("planId") UUID planId,
        @RequestBody JsonNode body
    ) {
        var owner = scope(authorization);
        if (!assistant.enabled()) {
            throw new Requirements.Rejected(
                FailureKind.UNAVAILABLE,
                "ASSISTANT_GENERATION_DISABLED"
            );
        }
        if (!body.has("expectedQuestionRevision") || !body.has("expectedRequirementsRevision")) {
            throw new Requirements.Rejected(
                FailureKind.PRECONDITION_REQUIRED,
                "REQUIREMENT_REVISIONS_REQUIRED"
            );
        }
        try {
            plans.submitRequirementAnswer(answers, owner, planId, body);
        } catch (IllegalArgumentException invalid) {
            if (invalid instanceof Requirements.Rejected rejected) {
                throw rejected;
            }
            throw Requirements.invalid("INVALID_REQUIREMENT_ANSWER");
        }
        return collaboration.read(owner, planId).requirements();
    }

    @GetMapping("/consultations/{taskId}")
    public ConsultationStatus consultation(
        @RequestHeader(value = "Authorization", required = false) String authorization,
        @PathVariable("planId") UUID planId,
        @PathVariable("taskId") UUID taskId
    ) {
        var task = collaboration
            .read(scope(authorization), planId)
            .consultations()
            .tasks()
            .get(taskId);
        if (task == null) {
            throw new Requirements.Rejected(FailureKind.NOT_FOUND, "CONSULTATION_UNAVAILABLE");
        }
        return status(task);
    }

    @GetMapping("/consultations")
    public List<ConsultationStatus> consultations(
        @RequestHeader(value = "Authorization", required = false) String authorization,
        @PathVariable("planId") UUID planId
    ) {
        return collaboration
            .read(scope(authorization), planId)
            .consultations()
            .tasks()
            .values()
            .stream()
            .sorted(Comparator.comparing(Consultations.Task::id))
            .map(AssistantRequirementsController::status)
            .toList();
    }

    @PostMapping("/consultations/{taskId}/cancel")
    public ConsultationStatus cancel(
        @RequestHeader(value = "Authorization", required = false) String authorization,
        @PathVariable("planId") UUID planId,
        @PathVariable("taskId") UUID taskId,
        @RequestBody Cancellation request
    ) {
        var owner = scope(authorization);
        if (request.expectedTaskRevision() == null) {
            throw new Requirements.Rejected(
                FailureKind.PRECONDITION_REQUIRED,
                "CONSULTATION_REVISION_REQUIRED"
            );
        }
        return status(
            collaboration.cancel(
                owner,
                planId,
                taskId,
                request.expectedTaskRevision(),
                request.requestKey()
            )
        );
    }

    private static ConsultationStatus status(Consultations.Task task) {
        return new ConsultationStatus(
            task.id(),
            task.status(),
            task.revision(),
            task.exchanges(),
            task.children()
        );
    }

    @ExceptionHandler(Requirements.Rejected.class)
    ResponseEntity<Map<String, String>> rejected(Requirements.Rejected exception) {
        return ResponseEntity.status(ApplicationFailureHandler.status(exception.kind())).body(
            Map.of("code", exception.getMessage())
        );
    }

    private AuthorizedPlanningContext.Scope scope(String authorization) {
        return contexts.scope(identity.parseBearerToken(authorization), authorization);
    }
}
