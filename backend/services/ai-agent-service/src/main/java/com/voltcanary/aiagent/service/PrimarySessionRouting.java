package com.voltcanary.aiagent.service;

import com.voltcanary.aiagent.devicegroup.DeviceGroupSkill;
import com.voltcanary.aiagent.llm.AiResolvedModel;
import com.voltcanary.aiagent.model.AgentTool;
import com.voltcanary.aiagent.orchestration.contract.AssistantProtocol;
import com.voltcanary.aiagent.orchestration.contract.SkillRegistry;
import com.voltcanary.aiagent.orchestration.plan.IntentOrchestration;
import com.voltcanary.aiagent.orchestration.plan.OrchestrationPorts;
import com.voltcanary.aiagent.settings.PrimaryExecutionProfile;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import lombok.RequiredArgsConstructor;

/** Chooses the skills a session is offered and pins the routing policy to them. */
@RequiredArgsConstructor
public final class PrimarySessionRouting {

    private final SkillRegistry registry;
    private final PrimaryDomain domain;
    private final AuthorizedPlanningContext authority;
    private final PrimaryExecutionProfile profile;
    private final WidgetCatalogueSearch catalogueSearch;

    /** The offered intents in the order of the policy, and the skills they allow. */
    record Offer(List<String> intents, IntentOrchestration.Skills skills) {}

    Offer offer(OrchestrationPorts.Session session) {
        var capabilities = domain.capabilities(session);
        var intents = offeredIntents(capabilities);
        return new Offer(
            intents,
            new IntentOrchestration.Skills(Set.copyOf(intents), capabilities)
        );
    }

    PrimaryRoutingPolicy policy(AiResolvedModel selected, Offer offer) {
        return PrimaryRoutingPolicy.of(
            selected,
            profile,
            offer.intents(),
            catalogueSearch.identity(),
            registry.versionDigest(offer.skills().authorized(), offer.skills().capabilities())
        );
    }

    private List<String> offeredIntents(Set<String> capabilities) {
        var allNames = Stream.concat(
            Arrays.stream(AgentTool.values()).map(Enum::name),
            Stream.of(DashboardSkillContract.REFINE, DeviceGroupSkill.INTENT)
        )
            .filter(
                intent ->
                    !AgentTool.CREATE_DATA_SOURCE.name().equals(intent) ||
                    authority.hslSourceAvailable()
            )
            .toList();
        var available = registry
            .catalogue(Set.copyOf(allNames), capabilities)
            .stream()
            .map(AssistantProtocol.IntentSummary::intentId)
            .collect(Collectors.toSet());
        return allNames.stream().filter(available::contains).toList();
    }
}
