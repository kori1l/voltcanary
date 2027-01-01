package com.voltcanary.aiagent.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.voltcanary.aiagent.i18n.AssistantMessages;
import com.voltcanary.aiagent.model.AgentPlan;
import com.voltcanary.aiagent.orchestration.contract.AssessmentVerdict;
import com.voltcanary.aiagent.orchestration.contract.AssistantProtocol;
import com.voltcanary.aiagent.orchestration.contract.SkillRegistry;
import com.voltcanary.aiagent.orchestration.plan.IntentPlans;
import com.voltcanary.aiagent.orchestration.plan.OrchestrationPorts;
import com.voltcanary.aiagent.orchestration.plan.RoutedIntentModels;
import com.voltcanary.aiagent.orchestration.plan.StepPreparationFailure;
import com.voltcanary.aiagent.port.AssistantTraceRecorder;
import com.voltcanary.aiagent.port.TraceStatus;
import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;

/** Optional application assessment; structural verification remains in the existing pure verifier. */
@RequiredArgsConstructor
public final class DashboardAssessment {

    private static final long MAX_REPORTED_FAILED_CRITERIA = 4;

    private final ObjectMapper mapper;
    private final RoutedIntentModels models;
    private final AssistantTraceRecorder traces;

    public void verify(
        IntentPlans.ModelInput input,
        OrchestrationPorts.Session session,
        AgentPlan plan,
        AssistantProtocol.RefinementOutcome outcome
    ) {
        JsonNode definition = mapper.valueToTree(
            plan.actions().getFirst().parameters().get("definition")
        );
        if (!definition.isObject()) {
            throw IntentPlans.reject("ASSESSMENT_CANDIDATE_MISSING");
        }
        String digest = SkillRegistry.digest(definition.toString());
        var candidate = mapper.createObjectNode().put("candidateDigest", digest);
        candidate.set("definition", definition);
        // The server's own comparison with the accepted version, never the writer's description.
        candidate
            .putObject("actualDifference")
            .put("outcome", outcome.type().name())
            .set("changes", mapper.valueToTree(outcome.changes()));
        UUID call = UUID.nameUUIDFromBytes(
            (input.token().requestId() + ":assessment:" + digest).getBytes(StandardCharsets.UTF_8)
        );
        var report = models.assess(input, session, call, candidate);
        validateEvidence(report, digest, definition);
        boolean accepted = report.verdict() == AssessmentVerdict.SATISFIED;
        traces.append(
            new AssistantTraceRecorder.Correlation(
                session.owner(),
                input.state().conversationId(),
                input.currentMessage().messageId(),
                input.token().requestId(),
                input.token().requestId()
            ),
            call,
            "OUTCOME_VERIFICATION",
            accepted ? TraceStatus.PASSED : TraceStatus.FAILED,
            accepted ? null : "INTENT_OUTCOME_" + report.verdict(),
            null,
            Map.of(
                "candidateDigest",
                digest,
                "verdict",
                report.verdict().name(),
                "checks",
                report.checks(),
                "assessmentVersion",
                DashboardAssessmentGuide.VERSION
            )
        );
        if (!accepted) {
            throw new StepPreparationFailure(
                new AssistantProtocol.Diagnostic(
                    "OUTCOME",
                    "INTENT_OUTCOME_" + report.verdict(),
                    AssistantMessages.REQUEST_COMPLIANCE_CHECK_FAILED.text() +
                        report
                            .checks()
                            .stream()
                            .filter(check -> check.verdict() != AssessmentVerdict.SATISFIED)
                            .map(AssistantProtocol.AssessmentCheck::criterion)
                            .limit(MAX_REPORTED_FAILED_CRITERIA)
                            .collect(Collectors.joining("; ")),
                    List.of(),
                    report.verdict() == AssessmentVerdict.REJECTED
                )
            );
        }
    }

    public static void validateEvidence(
        AssistantProtocol.AssessmentResponse report,
        String digest,
        JsonNode definition
    ) {
        if (!digest.equals(report.candidateDigest())) {
            throw IntentPlans.reject("ASSESSMENT_DIGEST_CHANGED");
        }
        var keys = new HashSet<String>();
        definition.path("widgets").forEach(widget -> keys.add(widget.path("id").asText()));
        if (
            report
                .checks()
                .stream()
                .anyMatch(check -> !keys.containsAll(check.widgetKeys()))
        ) {
            throw IntentPlans.reject("ASSESSMENT_WIDGET_EVIDENCE_INVALID");
        }
        AssessmentVerdict verdict = AssessmentVerdict.SATISFIED;
        for (var check : report.checks()) {
            if (check.verdict() == AssessmentVerdict.REJECTED) {
                verdict = AssessmentVerdict.REJECTED;
                break;
            }
            if (check.verdict() == AssessmentVerdict.UNCERTAIN) {
                verdict = AssessmentVerdict.UNCERTAIN;
            }
        }
        if (report.verdict() != verdict) {
            throw IntentPlans.reject("ASSESSMENT_VERDICT_INCONSISTENT");
        }
    }
}
