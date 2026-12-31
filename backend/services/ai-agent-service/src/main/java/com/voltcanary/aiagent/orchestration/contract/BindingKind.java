package com.voltcanary.aiagent.orchestration.contract;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonValue;
import java.util.Arrays;

/** Canonical binding variants; planner-only resource references must first be lowered. */
public enum BindingKind {
    LITERAL("literal"),
    FACT_REF("fact_ref"),
    STEP_OUTPUT("step_output");

    private final String wireValue;

    BindingKind(String wireValue) {
        this.wireValue = wireValue;
    }

    @JsonValue
    public String wireValue() {
        return wireValue;
    }

    @JsonCreator(mode = JsonCreator.Mode.DELEGATING)
    public static BindingKind fromWire(String value) {
        return Arrays.stream(values())
            .filter(kind -> kind.wireValue.equals(value))
            .findFirst()
            .orElseThrow(() ->
                new IllegalArgumentException("Unsupported canonical binding kind: " + value)
            );
    }

    public void require(BindingKind expected) {
        if (this != expected) {
            throw new IllegalArgumentException("Binding kind does not match its variant");
        }
    }
}
