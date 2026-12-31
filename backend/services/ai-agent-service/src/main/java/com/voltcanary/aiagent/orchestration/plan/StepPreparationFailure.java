package com.voltcanary.aiagent.orchestration.plan;

import com.voltcanary.aiagent.orchestration.contract.AssistantProtocol.Diagnostic;
import com.voltcanary.aiagent.orchestration.contract.AssistantProtocol.RefinementOutcome;
import java.util.Optional;

/** Safe compiler/verifier diagnostic. Only preparation may be repaired; mutations never are. */
public final class StepPreparationFailure extends RuntimeException {

    private final Diagnostic diagnostic;
    private final RefinementOutcome outcome;

    public StepPreparationFailure(Diagnostic diagnostic) {
        this(diagnostic, null);
    }

    public StepPreparationFailure(Diagnostic diagnostic, RefinementOutcome outcome) {
        super(diagnostic.code());
        this.diagnostic = diagnostic;
        this.outcome = outcome;
    }

    /** The rejected verification behind this failure, when one was reached. */
    public Optional<RefinementOutcome> outcome() {
        return Optional.ofNullable(outcome);
    }

    public Diagnostic diagnostic() {
        return diagnostic;
    }
}
