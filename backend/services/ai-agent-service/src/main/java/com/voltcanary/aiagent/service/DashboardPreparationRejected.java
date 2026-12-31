package com.voltcanary.aiagent.service;

import com.voltcanary.aiagent.orchestration.contract.DiagnosticCategory;

/** A model-generated composition failed read-only preparation; it is not an operator task. */
public final class DashboardPreparationRejected extends RuntimeException {

    private final String category;
    private final String code;
    private final boolean retriable;

    DashboardPreparationRejected(String diagnostics) {
        this(
            DiagnosticCategory.INVALID_PLAN.name(),
            "DOMAIN_PREPARATION_REJECTED",
            diagnostics,
            true
        );
    }

    public DashboardPreparationRejected(
        String category,
        String code,
        String diagnostics,
        boolean retriable
    ) {
        super(diagnostics);
        this.category = category;
        this.code = code;
        this.retriable = retriable;
    }

    public String category() {
        return category;
    }

    public String code() {
        return code;
    }

    public boolean retriable() {
        return retriable;
    }
}
