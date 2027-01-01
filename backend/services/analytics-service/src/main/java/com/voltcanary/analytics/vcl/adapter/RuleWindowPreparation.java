package com.voltcanary.analytics.vcl.adapter;

import com.voltcanary.analytics.vcl.VclWindowAggregateKernel;
import com.voltcanary.vcl.VclCompilation;
import com.voltcanary.vcl.VclCompiler;
import com.voltcanary.vcl.VclException;
import com.voltcanary.vcl.VclGraphMethod;
import java.util.UUID;
import lombok.RequiredArgsConstructor;

/** Binds one window aggregate over a journal source to its captured input. */
@RequiredArgsConstructor
final class RuleWindowPreparation {

    private final RuleCompilationSnapshot snapshot;

    /**
     * Bound assignment and reduction input for one pure window operator over a direct journal
     * source.
     */
    RuleJournalWindowBatch prepareJournalWindowBatch(
        VclCompiler compiler,
        String nodeId,
        long membershipBudget
    ) {
        return prepareJournalWindowBatch(compiler, nodeId, membershipBudget, false);
    }

    RuleJournalWindowBatch prepareJournalWindowBatch(
        VclCompiler compiler,
        String nodeId,
        long membershipBudget,
        boolean ranged
    ) {
        return prepareJournalWindowBatch(
            snapshot.compile(compiler),
            null,
            nodeId,
            membershipBudget,
            ranged
        );
    }

    RuleJournalWindowBatch prepareJournalWindowBatch(
        VclCompilation compilation,
        RulePreparedLookups prepared,
        String nodeId,
        long membershipBudget,
        boolean ranged
    ) {
        if (membershipBudget <= 0) {
            throw new VclException("WINDOW_MEMBERSHIP_BUDGET_INVALID", "");
        }
        if (snapshot.journals.isEmpty()) {
            throw new VclException("WINDOW_JOURNAL_REQUIRED", "");
        }
        var node = compilation
            .graph()
            .stream()
            .filter(
                candidate ->
                    candidate.id().equals(nodeId) &&
                    candidate.method() == VclGraphMethod.WINDOW_AGGREGATE
            )
            .findFirst()
            .orElseThrow(() -> new VclException("WINDOW_OPERATOR_REQUIRED", ""));
        var input = JournalInputRows.read(compilation, node, prepared);
        var source = input.source();
        var config = source.config();
        var target = new SourceBindingSnapshots.Target(
            UUID.fromString(config.path("bindingId").asText()),
            config.path("schemaRevision").longValue()
        );
        var journal = snapshot.journals.get(target);
        if (journal == null) {
            throw new VclException("SOURCE_CAPTURE_UNAVAILABLE", "");
        }
        long rows = journal.retainedObservationCount();
        if (!ranged && rows > VclWindowAggregateKernel.MAX_INPUTS) {
            throw new VclException("WINDOW_BATCH_INPUT_LIMIT", "");
        }

        var plan = VclWindowAggregateKernel.Plan.compile(
            compilation,
            nodeId,
            snapshot.decimalPolicy()
        );
        long memberships = ranged ? membershipBudget : rows * plan.windows().maximumFanout();
        if (memberships > membershipBudget) {
            throw new VclException("WINDOW_MEMBERSHIP_BUDGET_EXCEEDED", "");
        }
        var owner = prepared == null ? snapshot.metadata() : prepared.metadata();
        owner.reauthorizeInputs();
        return new RuleJournalWindowBatch(
            snapshot,
            compilation,
            prepared,
            node,
            input,
            journal,
            plan,
            memberships
        );
    }
}
