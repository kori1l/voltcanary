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
        var outputs = new LinkedHashMap<String, Map<String, String>>();
        for (var intent : registry.catalogue(authority.authorized(), authority.capabilities())) {
            var types = new LinkedHashMap<String, String>();
            var manifest = registry.manifest(
                intent.intentId(),
                authority.authorized(),
                authority.capabilities()
            );
            for (var rule : manifest.parameterRules()) {
                if (intent.inputKeys().contains(rule.field())) {
                    types.put(rule.field(), rule.type());
                }
            }
            inputs.put(intent.intentId(), types);
            var produced = new LinkedHashMap<String, String>();
            manifest.outputs().forEach(output -> produced.put(output.key(), output.type()));
            outputs.put(intent.intentId(), produced);
        }
        var facts = new LinkedHashMap<String, String>();
        input
            .state()
            .facts()
            .forEach(value -> facts.put(value.fact().factId(), value.type()));
        var steps = new LinkedHashMap<String, String>();
        input
            .state()
            .steps()
            .forEach(step -> steps.put(step.stepId(), step.intentId()));
        return new PlannerBindingScope(inputs, facts, outputs, steps);
    }
}
