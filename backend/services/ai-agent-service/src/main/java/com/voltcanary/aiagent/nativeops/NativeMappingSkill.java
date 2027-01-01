package com.voltcanary.aiagent.nativeops;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.voltcanary.aiagent.orchestration.context.ContextLoaderIds;
import com.voltcanary.aiagent.orchestration.contract.AssistantProtocol;
import com.voltcanary.aiagent.orchestration.contract.ParameterProposalPolicy;
import com.voltcanary.aiagent.orchestration.contract.ProtocolValidator;
import com.voltcanary.aiagent.orchestration.contract.SkillConfirmation;
import com.voltcanary.aiagent.orchestration.contract.SkillExecutionMode;
import com.voltcanary.aiagent.orchestration.contract.SkillRegistry;
import com.voltcanary.vcl.VclBooleanTokens;
import com.voltcanary.vcl.VclSourceMappingMethod;
import com.voltcanary.vcl.VclSourceMappingReview;
import java.util.List;
import java.util.Map;
import java.util.Set;

public final class NativeMappingSkill {

    public static final String INTENT = "APPLY_SOURCE_MAPPING";
    static final String COMMAND = INTENT + ":command:1";
    private static final long MAX_CONTEXT_BYTES = 100_000L;

    private NativeMappingSkill() {}

    public static SkillRegistry.Package create(ObjectMapper mapper, ProtocolValidator validator) {
        var command = commandSchema(validator);
        var input = command.deepCopy();
        input.remove("required");
        var output = validator.projection("stepResponse");
        var properties = output.withObject("/$defs/command/properties");
        properties.putObject("schemaId").put("const", COMMAND);
        properties.putObject("schemaVersion").put("const", "1");
        properties.set("payload", command);
        String text =
            "Prepare a reviewed Boolean source mapping only for the explicitly selected source binding. " +
            "Use a field ID from workflow.context and exact user-provided tokens and sample. Ask for missing values. " +
            "The owner computes the preview. Never claim the mapping was applied.";
        var rules = List.of(
            new AssistantProtocol.ManifestParameterRulesItem(
                "fieldId",
                "string",
                true,
                false,
                "Field",
                null,
                List.of(),
                ParameterProposalPolicy.USER_ONLY
            ),
            new AssistantProtocol.ManifestParameterRulesItem(
                "sample",
                "string",
                true,
                false,
                "Sample",
                (long) VclSourceMappingReview.MAX_SAMPLE_TEXT_CODE_POINTS,
                List.of(),
                ParameterProposalPolicy.USER_ONLY
            ),
            new AssistantProtocol.ManifestParameterRulesItem(
                "conversion",
                "object",
                true,
                false,
                "Boolean tokens",
                null,
                List.of(),
                ParameterProposalPolicy.USER_ONLY
            )
        );
        var manifest = new AssistantProtocol.Manifest(
            AssistantProtocol.VERSION,
            "skill.manifest",
            "native-source-mapping",
            "1",
            INTENT,
            "Prepare a reviewed Boolean mapping for an explicitly selected VCL source binding.",
            List.of(AssistantProtocol.VERSION),
            INTENT + ":input:1",
            INTENT + ":output:1",
            COMMAND,
            rules,
            List.of(),
            SkillExecutionMode.MODEL,
            SkillConfirmation.REVIEW_REQUIRED,
            List.of(ContextLoaderIds.WORKFLOW_CONTEXT),
            List.of(INTENT),
            List.of("SCOPED_DOMAIN_PREPARATION", "IMMUTABLE_REVIEW"),
            "primary",
            MAX_CONTEXT_BYTES,
            new AssistantProtocol.ManifestInstructions(text, SkillRegistry.digest(text))
        );
        Map<String, JsonNode> schemas = Map.of(
            INTENT + ":input:1",
            input,
            INTENT + ":output:1",
            output,
            COMMAND,
            command,
            ContextLoaderIds.WORKFLOW_ARGUMENTS_SCHEMA,
            mapper.createObjectNode().put("type", "object").put("additionalProperties", false)
        );
        return new SkillRegistry.Package(
            mapper.valueToTree(manifest),
            schemas,
            Set.of(NativeTableSkill.CAPABILITY),
            Map.of(ContextLoaderIds.WORKFLOW_CONTEXT, ContextLoaderIds.WORKFLOW_ARGUMENTS_SCHEMA),
            Set.of()
        );
    }

    static ObjectNode commandSchema(ProtocolValidator validator) {
        return (ObjectNode) validator.parse(
            """
            {"type":"object","additionalProperties":false,"required":["fieldId","sample","conversion"],
             "properties":{"fieldId":{"type":"string","format":"uuid"},"sample":{"type":"string","minLength":1,"maxLength":%s},
             "conversion":{"type":"object","additionalProperties":false,"required":["method","trueTokens","falseTokens"],
             "properties":{"method":{"const":"%s"},
             "trueTokens":{"type":"array","minItems":1,"maxItems":%s,"items":{"type":"string","minLength":1,"maxLength":%s}},
             "falseTokens":{"type":"array","minItems":1,"maxItems":%s,"items":{"type":"string","minLength":1,"maxLength":%s}}}}}}
            """.formatted(
                VclSourceMappingReview.MAX_SAMPLE_TEXT_CODE_POINTS,
                VclSourceMappingMethod.PARSE_BOOLEAN.wireValue(),
                VclBooleanTokens.MAX_TOKENS_PER_VALUE,
                VclBooleanTokens.MAX_TOKEN_CODE_POINTS,
                VclBooleanTokens.MAX_TOKENS_PER_VALUE,
                VclBooleanTokens.MAX_TOKEN_CODE_POINTS
            )
        );
    }
}
