package com.voltcanary.aiagent.adapter;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.voltcanary.aiagent.orchestration.contract.ModelOutputMode;
import com.voltcanary.aiagent.orchestration.contract.SkillRegistry;
import com.voltcanary.aiagent.orchestration.routing.ModelRouting;
import com.voltcanary.common.test.LanguageFixtures;
import org.junit.jupiter.api.Test;

class PreparedExchangeFactoryTest {

    private final ObjectMapper mapper = new ObjectMapper();
    private final PreparedExchangeFactory factory = new PreparedExchangeFactory(mapper);

    @Test
    void preservesTheExactInputAndDigest() throws Exception {
        String input = LanguageFixtures.text(
            "ai-agent-service-ru-fixtures",
            "PreparedExchangeFactoryTest.sample1"
        );
        String body = mapper
            .createObjectNode()
            .put("instructions", "instructions")
            .put("input", input)
            .toString();
        var exchange = factory.prepare(body, ModelOutputMode.JSON_TEXT);
        assertEquals(input, exchange.input());
        assertEquals(SkillRegistry.digest(body), exchange.digest());
    }

    @Test
    void rejectsChangedToolSelectionAndAnUnexpectedSchema() {
        var body = mapper.createObjectNode().put("instructions", "instructions").put("input", "{}");
        body.putArray("tools")
            .addObject()
            .put("name", "assistant_proposal")
            .putObject("parameters");
        body.putObject("tool_choice").put("name", "different_tool");
        body.put("parallel_tool_calls", false);
        assertThrows(ModelRouting.Stop.class, () ->
            factory.prepare(body.toString(), ModelOutputMode.NATIVE_TOOLS)
        );
        assertThrows(ModelRouting.Stop.class, () ->
            factory.prepare(body.toString(), ModelOutputMode.JSON_TEXT)
        );
    }
}
