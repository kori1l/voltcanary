package com.voltcanary.analytics.vcl.adapter;

import com.voltcanary.analytics.vcl.RuleStartCheckpoint;
import com.voltcanary.analytics.vcl.SpatialFeatureSnapshot;
import com.voltcanary.vcl.VclCompiler;
import com.voltcanary.vcl.VclException;
import com.voltcanary.vcl.VclGraphMethod;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;
import lombok.RequiredArgsConstructor;

/** Selects the one supported evaluator profile of a document and digests its plan. */
@RequiredArgsConstructor
final class RuleEvaluatorPlans {

    private final RuleCompilationSnapshot snapshot;

    String digest(
        VclCompiler compiler,
        RuleStartCheckpoint checkpoint,
        RulePreparedLookups lookups,
        Supplier<List<SpatialFeatureSnapshot>> circles,
        String bundleDigest
    ) {
        var intervalNodes = nodes(VclGraphMethod.INTERVAL_UNION_WINDOW);
        var windowNodes = nodes(VclGraphMethod.WINDOW_AGGREGATE);
        var sustainedNodes = nodes(VclGraphMethod.SUSTAINED);
        if (
            (!checkpoint.references().isEmpty() &&
                intervalNodes.size() + windowNodes.size() != 1) ||
            checkpoint.source().sources().size() != 1 ||
            !checkpoint.source().sources().getFirst().proof().qualifiesEventTime()
        ) {
            throw new VclException("EVALUATOR_PROFILE_UNAVAILABLE", "");
        }
        String planDigest;
        if (intervalNodes.size() == 1 && windowNodes.isEmpty() && sustainedNodes.isEmpty()) {
            String node = intervalNodes.getFirst();
            planDigest =
                lookups == null
                    ? snapshot.intervals().intervalEvaluatorPlanDigest(compiler, node, bundleDigest)
                    : lookups.intervalEvaluatorPlanDigest(node, bundleDigest);
        } else if (!intervalNodes.isEmpty()) {
            throw new VclException("EVALUATOR_PROFILE_UNAVAILABLE", "");
        } else if (windowNodes.size() == 1 && sustainedNodes.isEmpty()) {
            String node = windowNodes.getFirst();
            var batch =
                lookups == null
                    ? snapshot
                          .windows()
                          .prepareJournalWindowBatch(
                              compiler,
                              node,
                              RuleJournalWindowBatch.MEMBERSHIP_BUDGET,
                              true
                          )
                    : lookups.journalAggregate(node);
            planDigest = batch.evaluatorPlanDigest();
        } else if (windowNodes.isEmpty() && sustainedNodes.size() == 1) {
            planDigest = snapshot
                .sustained()
                .sustainedEvaluatorPlanDigest(compiler, sustainedNodes.getFirst(), bundleDigest);
        } else if (windowNodes.isEmpty() && sustainedNodes.isEmpty()) {
            planDigest = snapshot
                .sessions()
                .sessionEvaluatorPlanDigest(compiler, circles, bundleDigest);
        } else {
            throw new VclException("EVALUATOR_PROFILE_UNAVAILABLE", "");
        }
        return planDigest;
    }

    List<String> nodes(VclGraphMethod method) {
        var nodes = new ArrayList<String>();
        for (var node : snapshot.document.spec().path("nodes")) {
            if (method.matches(node.path("method"))) {
                nodes.add(node.path("id").textValue());
            }
        }
        return nodes;
    }
}
