package com.voltcanary.aiagent;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.fasterxml.jackson.databind.JsonMappingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.voltcanary.aiagent.orchestration.contract.AssistantProtocol;
import com.voltcanary.aiagent.orchestration.contract.StepOutcome;
import org.junit.jupiter.api.Test;

class StepOutcomeWireTest {

    private final ObjectMapper mapper = new ObjectMapper();

    @Test
    void stepOutcomeKeepsItsWireValueAndRejectsUnknownValues() throws Exception {
        var response = mapper.readValue(
            """
            {"version":"assistant-v2","kind":"step.response","outcome":"REPLAN_REQUIRED","explanation":"retry"}
            """,
            AssistantProtocol.StepResponse.class
        );
        var replan = assertInstanceOf(AssistantProtocol.StepResponseReplanRequired.class, response);
        assertEquals(StepOutcome.REPLAN_REQUIRED, replan.outcome());
        assertEquals("REPLAN_REQUIRED", mapper.valueToTree(response).path("outcome").asText());
        assertThrows(JsonMappingException.class, () ->
            mapper.readValue(
                """
                {"version":"assistant-v2","kind":"step.response","outcome":"UNKNOWN","explanation":"retry"}
                """,
                AssistantProtocol.StepResponse.class
            )
        );
    }
}
