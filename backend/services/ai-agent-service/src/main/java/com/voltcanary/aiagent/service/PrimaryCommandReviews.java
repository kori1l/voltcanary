package com.voltcanary.aiagent.service;

import com.voltcanary.aiagent.settings.PrimaryExecutionProfile;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.voltcanary.aiagent.llm.AiResolvedModel;
import com.voltcanary.aiagent.orchestration.plan.OrchestrationPorts;
import com.voltcanary.aiagent.orchestration.plan.RoutedIntentModels;
import com.voltcanary.aiagent.port.AssistantTraceRecorder;
import lombok.RequiredArgsConstructor;

/** Prepares the review of a command; the model judges a dashboard first when the profile asks for it. */
@RequiredArgsConstructor
public final class PrimaryCommandReviews {

    private final ObjectMapper mapper;
    private final PrimaryDomain domain;
    private final PrimaryExecutionProfile profile;
    private final AssistantTraceRecorder traces;

    OrchestrationPorts.CommandReviews open(RoutedIntentModels models, AiResolvedModel selected) {
        var assessment = new DashboardAssessment(mapper, models, traces);
        return (input, skill, command, session) ->
            domain.prepare(
                input,
                skill,
                command,
                session,
                selected,
                (candidatePlan, context, refinement) -> {
                    if (profile.modelJudge()) assessment.verify(
                        input,
                        session,
                        candidatePlan,
                        refinement.outcome()
                    );
                }
            );
    }
}
