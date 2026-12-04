package com.voltcanary.aiagent.adapter;

import com.voltcanary.aiagent.orchestration.contract.BindingKind;
import java.util.Arrays;
import java.util.Optional;

/** Shapes observed while projecting canonical bindings; the registered schema still governs admission. */
enum PlannerBindingKind {
    LITERAL(BindingKind.LITERAL),
    FACT_REF(BindingKind.FACT_REF),
    STEP_OUTPUT(BindingKind.STEP_OUTPUT),
    RESOURCE_REFS("resource_refs");

    private final String wireValue;

    PlannerBindingKind(BindingKind kind) {
        this(kind.wireValue());
    }

    PlannerBindingKind(String wireValue) {
        this.wireValue = wireValue;
    }

    String wireValue() {
        return wireValue;
    }

    static Optional<PlannerBindingKind> inspect(String value) {
        return Arrays.stream(values())
            .filter(kind -> kind.wireValue.equals(value))
            .findFirst();
    }
}
