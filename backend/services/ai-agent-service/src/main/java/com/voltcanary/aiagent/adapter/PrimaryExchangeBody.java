package com.voltcanary.aiagent.adapter;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.voltcanary.aiagent.domain.AiModelConfig;
import com.voltcanary.aiagent.orchestration.contract.ModelOutputMode;
import com.voltcanary.aiagent.orchestration.routing.StrictOutputProjection;

/** The provider body of one exchange and, in a strict mode, the projection that reads its answer. */
record PrimaryExchangeBody(String text, StrictOutputProjection projection) {
    private static final int MAX_OUTPUT_TOKENS = 12_000;

    /** Names of the strict response format or tool and the note that explains the wire format. */
    record Format(String schemaName, String tool, String toolDescription, String note) {}

    static PrimaryExchangeBody of(
        ObjectMapper mapper,
        AiModelConfig model,
        String instructions,
        String input,
        JsonNode schema,
        ModelOutputMode mode,
        Format format
    ) {
        Integer configured = model.getMaxOutputTokens();
        var body = mapper
            .createObjectNode()
            .put("model", model.getModelId())
            .put("instructions", instructions)
            .put("input", input)
            .put(
                "max_output_tokens",
                configured == null ? MAX_OUTPUT_TOKENS : Math.min(MAX_OUTPUT_TOKENS, configured)
            );
        if (model.getTemperature() != null) {
            body.put("temperature", model.getTemperature());
        }
        if (model.getTopP() != null) {
            body.put("top_p", model.getTopP());
        }
        if (mode == ModelOutputMode.JSON_TEXT) {
            return new PrimaryExchangeBody(body.toString(), null);
        }
        var projection = new StrictOutputProjection(mapper, schema);
        body.put(
            "instructions",
            instructions + "\nWire format " + StrictOutputProjection.VERSION + ": " + format.note()
        );
        if (mode == ModelOutputMode.STRICT_JSON) {
            body.putObject("text")
                .putObject("format")
                .put("type", "json_schema")
                .put("name", format.schemaName())
                .put("strict", true)
                .set("schema", projection.schema());
        } else {
            body.putArray("tools")
                .addObject()
                .put("type", "function")
                .put("name", format.tool())
                .put("description", format.toolDescription())
                .put("strict", true)
                .set("parameters", projection.schema());
            body.putObject("tool_choice").put("type", "function").put("name", format.tool());
            body.put("parallel_tool_calls", false);
        }
        return new PrimaryExchangeBody(body.toString(), projection);
    }
}
