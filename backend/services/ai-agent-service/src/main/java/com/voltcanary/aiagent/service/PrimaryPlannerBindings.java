package com.voltcanary.aiagent.service;

import com.voltcanary.aiagent.adapter.PlannerBindingScope;
import com.voltcanary.aiagent.orchestration.contract.SkillRegistry;
import com.voltcanary.aiagent.orchestration.plan.IntentOrchestration;
import com.voltcanary.aiagent.orchestration.plan.IntentPlans;
import java.util.LinkedHashMap;
import java.util.Map;

/** Projects owning types; similar UUID values do not establish compatibility. */
final class PrimaryPlannerBindings {

    private PrimaryPlannerBindings() {}

    static PlannerBindingScope scope(
        SkillRegistry registry,
        IntentPlans.ModelInput input,
        IntentOrchestration.Skills authority
    ) {
        var inputs = new LinkedHashMap<String, Map<String, String>>();
        for (var intent : registry.catalogue(authority.authorized(), authority.capabilities())) {
            var types = new LinkedHashMap<String, String>();
            for (var rule : registry
                .manifest(intent.intentId(), authority.authorized(), authority.capabilities())
                .parameterRules()) {
                if (intent.inputKeys().contains(rule.field())) {
                    types.put(rule.field(), rule.type());
                }
            }
            inputs.put(intent.intentId(), types);
        }
        var facts = new LinkedHashMap<String, String>();
        input
            .state()
            .facts()
            .forEach(value -> facts.put(value.fact().factId(), value.type()));
        return new PlannerBindingScope(inputs, facts);
    }
}
