package com.voltcanary.aiagent.service;

import static org.junit.jupiter.api.Assertions.*;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.voltcanary.aiagent.orchestration.contract.ProtocolValidator;
import com.voltcanary.aiagent.orchestration.contract.SkillRegistry;
import com.voltcanary.common.test.LanguageFixtures;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

class DashboardSkillContractTest {

    private final ObjectMapper mapper = new ObjectMapper();
    private final ProtocolValidator validator = new ProtocolValidator(mapper);
    private final Set<String> intents = Set.of(
        DashboardSkillContract.CREATE,
        DashboardSkillContract.REFINE,
        DashboardSkillContract.UPDATE
    );

    @Test
    void strictAndNativeProviderSchemasDoNotAdvertiseDataOperationsBeforeOwnerDiscovery() throws Exception {
        var registry = new SkillRegistry(
            validator,
            PrimarySkillPackages.build(mapper, validator, List.of())
        );
        var config = new com.voltcanary.aiagent.domain.AiModelConfig();
        config.setModelId("fixture");
        var transport = new com.voltcanary.aiagent.adapter.PrimaryModelTransport(
            mapper,
            new com.voltcanary.aiagent.llm.adapter.AiResolvedModel(null, config, "fixture"),
            null,
            null
        );
        var request = mapper
            .createObjectNode()
            .put("kind", "step.request")
            .put("intentId", DashboardSkillContract.CREATE);
        var data = request
            .putArray("loadResults")
            .addObject()
            .put("loaderId", "workflow.context")
            .putObject("data");
        data.putObject("context");
        data.set(
            "operationSchema",
            DashboardSkillContract.schema(mapper, DashboardSkillContract.CREATE, Map.of())
        );
        for (var mode : List.of(
            com.voltcanary.aiagent.orchestration.contract.ModelOutputMode.STRICT_JSON,
            com.voltcanary.aiagent.orchestration.contract.ModelOutputMode.NATIVE_TOOLS
        )) {
            var body = mapper.readTree(
                transport.serialize(
                    request,
                    registry.responseProjection(DashboardSkillContract.CREATE, intents, Set.of()),
                    mode
                )
            );
            var wire =
                mode == com.voltcanary.aiagent.orchestration.contract.ModelOutputMode.NATIVE_TOOLS
                    ? body.at("/tools/0/parameters")
                    : body.at("/text/format/schema");
            assertFalse(wire.toString().contains("\"show_history\""));
            assertFalse(wire.toString().contains("\"dataRef\""));
            assertTrue(wire.toString().contains("NEED_CONTEXT"));
            assertFalse(wire.toString().contains("\"PREPARED\""));
        }
        ((ObjectNode) data.path("context")).putArray("dashboardDataChoices");
        var loaded = mapper.readTree(
            transport.serialize(
                request,
                registry.responseProjection(DashboardSkillContract.CREATE, intents, Set.of()),
                com.voltcanary.aiagent.orchestration.contract.ModelOutputMode.NATIVE_TOOLS
            )
        );
        assertTrue(loaded.at("/tools/0/parameters").toString().contains("\"PREPARED\""));
        assertTrue(loaded.at("/tools/0/parameters").toString().contains("\"add_note\""));
    }

    @Test
    void noteOnlyCreationRequiresDiscoveryButRemainsSupportedForAnExplicitlyEmptyCatalogue() throws Exception {
        var note = mapper.readTree(
            "{\"protocol\":\"dashboard-operations-v1\",\"operations\":[{\"op\":\"rename_dashboard\",\"id\":\"name\",\"name\":\"Notes\"},{\"op\":\"add_note\",\"id\":\"note\",\"title\":\"Context\",\"text\":\"Actual requested note\"}]}"
        );
        assertTrue(
            assertThrows(IllegalArgumentException.class, () ->
                DashboardSkillContract.validate(
                    mapper,
                    validator,
                    DashboardSkillContract.CREATE,
                    note,
                    Map.of()
                )
            )
                .getMessage()
                .contains("NEED_CONTEXT")
        );
        assertDoesNotThrow(() ->
            DashboardSkillContract.validate(
                mapper,
                validator,
                DashboardSkillContract.CREATE,
                note,
                Map.of("dashboardDataChoices", List.of())
            )
        );
    }

    @Test
    void recordedInventedDataReferenceRequiresOwnerContextEvenWhenNoEnumWasProjected() throws Exception {
        var payload = mapper.readTree(
            """
            {"protocol":"dashboard-operations-v1","operations":[
            {"op":"rename_dashboard","id":"name","name":"Qualification"},
            {"op":"show_history","id":"power","dataRef":"f47bdb_power","view":"line","period":"LAST_1_HOUR"}]}
            """
        );
        for (var context : List.of(
            Map.<String, Object>of(),
            Map.<String, Object>of("dashboardDataChoices", List.of())
        )) {
            for (var variant : DashboardSkillContract.schema(
                mapper,
                DashboardSkillContract.CREATE,
                context
            ).at("/properties/operations/items/anyOf")) {
                assertFalse(variant.at("/properties/op/enum/0").asText().startsWith("show_"));
            }
            var failure = assertThrows(IllegalArgumentException.class, () ->
                DashboardSkillContract.validate(
                    mapper,
                    validator,
                    DashboardSkillContract.CREATE,
                    payload,
                    context
                )
            );
            assertTrue(failure.getMessage().contains("workflow.context"));
        }
    }

    @Test
    void scopedRenameSchemaRejectsAnOldTitleInAllDashboardSkills() {
        for (String intent : intents) {
            var schema = DashboardSkillContract.schema(
                mapper,
                intent,
                Map.of(
                    "dashboardDataChoices",
                    List.of(
                        Map.of(
                            "dataRef",
                            "current_ref",
                            "views",
                            List.of(Map.of("widgetType", "latest-value"))
                        )
                    ),
                    "requestedDashboardName",
                    LanguageFixtures.text(
                        "ai-agent-service-ru-fixtures",
                        "DashboardSkillContractTest.sample1"
                    )
                )
            );
            var payload = mapper
                .createObjectNode()
                .put("protocol", DashboardOperationProtocol.VERSION);
            var rename = payload
                .putArray("operations")
                .addObject()
                .put("op", "rename_dashboard")
                .put("id", "name");
            rename.put(
                "name",
                LanguageFixtures.text(
                    "ai-agent-service-ru-fixtures",
                    "DashboardSkillContractTest.sample2"
                )
            );
            if (DashboardSkillContract.CREATE.equals(intent)) {
                payload
                    .withArray("operations")
                    .addObject()
                    .put("op", "show_current")
                    .put("id", "current")
                    .put("dataRef", "current_ref");
            }
            validator.validateRegistered(schema, payload);
            rename.put(
                "name",
                LanguageFixtures.text(
                    "ai-agent-service-ru-fixtures",
                    "DashboardSkillContractTest.sample3"
                )
            );
            assertThrows(ProtocolValidator.RegisteredViolation.class, () ->
                validator.validateRegistered(schema, payload)
            );
        }
    }

    @Test
    void examplesValidateAgainstTheirSeparateVersionedContracts() {
        var registry = new SkillRegistry(
            validator,
            PrimarySkillPackages.build(mapper, validator, List.of())
        );
        for (String intent : intents) {
            assertEquals("2", registry.manifest(intent, intents, Set.of()).skillVersion());
            assertEquals(
                !intent.equals(DashboardSkillContract.CREATE),
                registry.inputSchema(intent, intents, Set.of()).path("properties").has("widgetKeys")
            );
            for (var example : DashboardSkillGuide.examples(mapper, intent)) {
                var response = example.path("response");
                validator.validateRegistered(
                    registry.responseProjection(intent, intents, Set.of()),
                    response
                );
                registry.validateCommand(intent, response.path("command"), intents, Set.of());
            }
        }
    }

    @Test
    void creationOmitsWidgetKeysRequiresOneNameAndUsesOnlyEarlierLocalReferences() throws Exception {
        var schema = DashboardSkillContract.schema(mapper, DashboardSkillContract.CREATE);
        assertFalse(schema.toString().contains("widgetKey"));
        var payload = DashboardSkillGuide.examples(mapper, DashboardSkillContract.CREATE)
            .get(1)
            .at("/response/command/payload");
        var context = Map.<String, Object>of(
            "dashboardDataChoices",
            List.of(
                Map.of(
                    "dataRef",
                    "speed_ref",
                    "views",
                    List.of(
                        Map.of("widgetType", "vehicle-value"),
                        Map.of("widgetType", "vehicle-timeline")
                    )
                ),
                Map.of(
                    "dataRef",
                    "position_ref",
                    "views",
                    List.of(Map.of("widgetType", "vehicle-map"))
                )
            )
        );
        DashboardSkillContract.validate(
            mapper,
            validator,
            DashboardSkillContract.CREATE,
            payload,
            context
        );
        for (var value : List.of(mapper.nullNode(), mapper.valueToTree("CURRENT_SPEED"))) {
            var invalid = payload.deepCopy();
            ((ObjectNode) invalid.at("/operations/3")).set("widgetKey", value);
            assertThrows(IllegalArgumentException.class, () ->
                DashboardSkillContract.validate(
                    mapper,
                    validator,
                    DashboardSkillContract.CREATE,
                    invalid,
                    Map.of()
                )
            );
        }
        var unnamed = payload.deepCopy();
        ((com.fasterxml.jackson.databind.node.ArrayNode) unnamed.path("operations")).remove(0);
        assertThrows(IllegalArgumentException.class, () ->
            validator.validateRegistered(schema, unnamed)
        );
        var twice = payload.deepCopy();
        ((com.fasterxml.jackson.databind.node.ArrayNode) twice.path("operations")).add(
            payload.at("/operations/0")
        );
        assertThrows(IllegalArgumentException.class, () ->
            validator.validateRegistered(schema, twice)
        );
        var nameOnly = payload.deepCopy();
        ((ObjectNode) nameOnly).putArray("operations").add(payload.at("/operations/0"));
        assertThrows(IllegalArgumentException.class, () ->
            validator.validateRegistered(schema, nameOnly)
        );
        var forward = payload.deepCopy();
        ((ObjectNode) forward.at("/operations/4")).put("target", "@future");
        assertEquals(
            "UNKNOWN_OR_FORWARD_LOCAL_WIDGET_REF",
            assertThrows(IllegalArgumentException.class, () ->
                DashboardSkillContract.validate(
                    mapper,
                    validator,
                    DashboardSkillContract.CREATE,
                    forward,
                    context
                )
            ).getMessage()
        );
        var normalized = mapper.valueToTree(
            DashboardSkillContract.domainPayload(mapper, DashboardSkillContract.CREATE, payload)
        );
        assertTrue(normalized.at("/operations/3/widgetKey").isNull());
        assertEquals("@speed", normalized.at("/operations/4/widgetKey").asText());
        assertFalse(normalized.at("/operations/4").has("target"));
        assertDoesNotThrow(() ->
            DashboardOperationProtocol.parse(
                DashboardSkillContract.domainPayload(
                    mapper,
                    DashboardSkillContract.CREATE,
                    payload
                ),
                mapper
            )
        );
    }

    @Test
    void editKeysAreSnapshotMembershipNotIdentifierShapeAndNeverBecomeCreations() throws Exception {
        var context = Map.<String, Object>of(
            "previousDashboardIntent",
            Map.of("widgets", List.of(Map.of("key", "CURRENT_SPEED")))
        );
        var payload = mapper.readTree(
            """
            {"protocol":"dashboard-operations-v1","operations":[
            {"op":"place_widgets","id":"top","targets":["CURRENT_SPEED"],"position":"TOP","anchor":null}]}
            """
        );
        for (String intent : List.of(
            DashboardSkillContract.REFINE,
            DashboardSkillContract.UPDATE
        )) {
            assertDoesNotThrow(() ->
                DashboardSkillContract.validate(mapper, validator, intent, payload, context)
            );
            var extraField = payload.deepCopy();
            ((ObjectNode) extraField.at("/operations/0")).put("width", "THIRD");
            var violation = assertThrows(ProtocolValidator.RegisteredViolation.class, () ->
                DashboardSkillContract.validate(mapper, validator, intent, extraField, context)
            );
            assertTrue(violation.locations().startsWith("operations[0].place_widgets:"));
            assertTrue(violation.locations().contains("additionalProperties"));
            for (String invalid : List.of(
                "foreign",
                "00000000-0000-0000-0000-000000000000",
                "@future"
            )) {
                var changed = payload.deepCopy();
                ((ObjectNode) changed.at("/operations/0")).putArray("targets").add(invalid);
                assertThrows(IllegalArgumentException.class, () ->
                    DashboardSkillContract.validate(mapper, validator, intent, changed, context)
                );
                assertEquals(invalid, changed.at("/operations/0/targets/0").asText());
            }
        }
        assertTrue(
            DashboardSkillContract.schema(mapper, DashboardSkillContract.UPDATE)
                .toString()
                .contains("restore_review")
        );
        assertFalse(
            DashboardSkillContract.schema(mapper, DashboardSkillContract.UPDATE)
                .toString()
                .contains("keep_review")
        );
        assertTrue(
            DashboardSkillContract.schema(mapper, DashboardSkillContract.REFINE)
                .toString()
                .contains("restore_review")
        );
    }

    @Test
    void creationExamplesLowerThroughExistingCompilerWithIndependentRoleAndOrderAssertions() throws Exception {
        var context = new DashboardOperationCompilerTest().context(false);
        var modelContext = new java.util.LinkedHashMap<>(context.context());
        modelContext.put(
            "dashboardDataChoices",
            context
                .refs()
                .stream()
                .filter(
                    ref ->
                        ref.kind() ==
                        com.voltcanary.aiagent.orchestration.contract.PlanningResourceKind.DASHBOARD_DATA
                )
                .map(ref -> {
                    var choice = new java.util.LinkedHashMap<>(ref.summary());
                    choice.put("dataRef", ref.ref());
                    return choice;
                })
                .toList()
        );
        for (var example : DashboardSkillGuide.examples(mapper, DashboardSkillContract.CREATE)) {
            var payload = mapper.readTree(
                example
                    .at("/response/command/payload")
                    .toString()
                    .replace("speed_ref", "data_speedKmh")
                    .replace("position_ref", "data_position")
            );
            DashboardSkillContract.validate(
                mapper,
                validator,
                DashboardSkillContract.CREATE,
                payload,
                modelContext
            );
            var envelope = DashboardOperationProtocol.parse(
                DashboardSkillContract.domainPayload(
                    mapper,
                    DashboardSkillContract.CREATE,
                    payload
                ),
                mapper
            );
            var compiled = DashboardOperationCompiler.compile(envelope, context, "persisted-turn");
            assertEquals(
                compiled.intent(),
                DashboardOperationCompiler.compile(envelope, context, "persisted-turn").intent()
            );
            var widgets = mapper.valueToTree(compiled.intent()).path("widgets");
            assertEquals("vehicle-value", widgets.get(0).path("type").asText());
            if (widgets.size() > 1) {
                assertEquals(3, widgets.size());
                assertEquals(
                    LanguageFixtures.text(
                        "ai-agent-service-ru-fixtures",
                        "DashboardSkillContractTest.sample4"
                    ),
                    widgets.get(0).path("title").asText()
                );
                assertEquals("vehicle-map", widgets.get(1).path("type").asText());
                assertEquals("vehicle-timeline", widgets.get(2).path("type").asText());
                assertEquals("line", widgets.get(2).path("visualization").asText());
            }
        }
    }
}
