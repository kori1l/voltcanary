package com.voltcanary.aiagent.orchestration.routing;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import org.junit.jupiter.api.Test;

class FailureDiagnosticsTest {

    @Test
    void causeChainIsBoundedAndDoesNotLeakProviderMessagesOrBodies() {
        var first = new IOException("private-provider-response");
        var second = new IOException("private-token", first);
        first.initCause(second);
        assertThat(BudgetedModelCalls.failureTypes(first)).containsExactly(
            "IOException",
            "IOException"
        );
        assertThat(BudgetedModelCalls.failureTypes(first).toString()).doesNotContain("private");
    }
}
