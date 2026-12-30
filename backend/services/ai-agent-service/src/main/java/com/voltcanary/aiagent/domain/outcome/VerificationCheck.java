package com.voltcanary.aiagent.domain.outcome;

/** Stable check IDs for audit, evaluation reports and recovery diagnostics. */
public enum VerificationCheck {
    GOAL_GROUNDED(VerificationFault.OUTCOME_MISSING),
    GOAL_COVERED(VerificationFault.OUTCOME_MISSING),
    OUTCOME_GOAL_LIVE(VerificationFault.OUTCOME_MISSING),
    WIDGET_PRESENT(VerificationFault.OUTCOME_MISSING),
    WIDGET_ROLE(VerificationFault.OUTCOME_MISSING),
    WIDGET_REMOVED(VerificationFault.OUTCOME_MISSING),
    WIDGET_VALUE(VerificationFault.OUTCOME_MISSING),
    WIDGET_SETTING(VerificationFault.OUTCOME_MISSING),
    WIDGET_SIZE(VerificationFault.OUTCOME_MISSING),
    WIDGET_ORDER(VerificationFault.OUTCOME_MISSING),
    DASHBOARD_VALUE(VerificationFault.OUTCOME_MISSING),
    EFFECT_PRESENT(VerificationFault.NO_EFFECT),
    WIDGET_IDENTITY(VerificationFault.UNEXPECTED_CHANGE),
    WIDGET_BINDING_CONSISTENT(VerificationFault.UNEXPECTED_CHANGE),
    REMOVAL_REQUESTED(VerificationFault.UNEXPECTED_CHANGE),
    CREATION_REQUESTED(VerificationFault.UNEXPECTED_CHANGE),
    CHANGE_REQUESTED(VerificationFault.UNEXPECTED_CHANGE),
    EXISTING_WIDGET_REUSED(VerificationFault.UNEXPECTED_CHANGE),
    WIDGET_FIELD_PRESERVED(VerificationFault.UNEXPECTED_CHANGE),
    DASHBOARD_FIELD_PRESERVED(VerificationFault.UNEXPECTED_CHANGE),
    WIDGET_SEQUENCE_PRESERVED(VerificationFault.UNEXPECTED_CHANGE),
    LAYOUT_STRUCTURE(VerificationFault.LAYOUT_CONFLICT),
    LAYOUT_BOUNDS(VerificationFault.LAYOUT_CONFLICT),
    LAYOUT_OVERLAP(VerificationFault.LAYOUT_CONFLICT),
    LAYOUT_GAP(VerificationFault.LAYOUT_CONFLICT),
    LAYOUT_PRESERVED(VerificationFault.LAYOUT_CONFLICT),
    LAYOUT_SIZE_PRESERVED(VerificationFault.LAYOUT_CONFLICT),
    LAYOUT_ORDER_PRESERVED(VerificationFault.LAYOUT_CONFLICT),
    LAYOUT_POSITION_PRESERVED(VerificationFault.LAYOUT_CONFLICT);

    private final VerificationFault fault;

    VerificationCheck(VerificationFault fault) {
        this.fault = fault;
    }

    public VerificationFault fault() {
        return fault;
    }
}
