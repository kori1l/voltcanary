package com.voltcanary.aiagent.service;

import static com.voltcanary.aiagent.GeneratedOutputDigests.FIXED_ID_PREFIX;
import static com.voltcanary.aiagent.GeneratedOutputDigests.canonical;
import static com.voltcanary.aiagent.GeneratedOutputDigests.withoutRandomIds;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockConstruction;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.voltcanary.aiagent.GeneratedOutputDigests;
import com.voltcanary.aiagent.adapter.PrimaryModelTransport;
import com.voltcanary.aiagent.adapter.PrimaryOutputCapabilities;
import com.voltcanary.aiagent.adapter.PrimaryPlannerProjection;
import com.voltcanary.aiagent.adapter.PrimaryPromptProjection;
import com.voltcanary.aiagent.adapter.PrivateKnowledgeSearchLoader;
import com.voltcanary.aiagent.adapter.ScopedDomainContextLoaders;
import com.voltcanary.aiagent.conversation.AssistantTraces;
import com.voltcanary.aiagent.devicegroup.DeviceGroupSkill;
import com.voltcanary.aiagent.domain.AiModelConfig;
import com.voltcanary.aiagent.domain.AiModelProvider;
import com.voltcanary.aiagent.domain.AiModelProviderType;
import com.voltcanary.aiagent.json.StableOrderModule;
import com.voltcanary.aiagent.llm.AiResolvedModel;
import com.voltcanary.aiagent.llm.adapter.AiAgentModelRunRecorder;
import com.voltcanary.aiagent.llm.adapter.AiModelResolver;
import com.voltcanary.aiagent.model.AgentAction;
import com.voltcanary.aiagent.model.AgentPlan;
import com.voltcanary.aiagent.model.AgentTool;
import com.voltcanary.aiagent.nativeops.NativeSourceCaptureLoader;
import com.voltcanary.aiagent.orchestration.collaboration.NameConsultation;
import com.voltcanary.aiagent.orchestration.context.BoundedSkillRequests;
import com.voltcanary.aiagent.orchestration.context.ConfirmedContext;
import com.voltcanary.aiagent.orchestration.context.ContextLoading;
import com.voltcanary.aiagent.orchestration.context.DialogueContext;
import com.voltcanary.aiagent.orchestration.context.StepContextLoads;
import com.voltcanary.aiagent.orchestration.contract.AssistantProtocol;
import com.voltcanary.aiagent.orchestration.contract.ModelOutputMode;
import com.voltcanary.aiagent.orchestration.contract.PlanningResourceKind;
import com.voltcanary.aiagent.orchestration.contract.ProtocolValidator;
import com.voltcanary.aiagent.orchestration.contract.SkillRegistry;
import com.voltcanary.aiagent.orchestration.plan.AgentGraphRunner;
import com.voltcanary.aiagent.orchestration.plan.IntentOrchestrations;
import com.voltcanary.aiagent.orchestration.plan.IntentPlanActions;
import com.voltcanary.aiagent.orchestration.plan.IntentPlanStore;
import com.voltcanary.aiagent.orchestration.plan.OrchestrationPorts;
import com.voltcanary.aiagent.orchestration.routing.AttemptLedger;
import com.voltcanary.aiagent.orchestration.routing.ModelProposalRejected;
import com.voltcanary.aiagent.orchestration.routing.RoutedModelCalls;
import com.voltcanary.aiagent.orchestration.routing.StrictOutputProjection;
import com.voltcanary.aiagent.port.AssistantTraceRecorder;
import com.voltcanary.aiagent.security.AuthenticatedUser;
import com.voltcanary.aiagent.service.AuthorizedPlanningContext.Prepared;
import com.voltcanary.aiagent.service.AuthorizedPlanningContext.ResourceRef;
import com.voltcanary.aiagent.service.AuthorizedPlanningContext.Scope;
import com.voltcanary.aiagent.settings.AiAgentProperties;
import com.voltcanary.aiagent.settings.PrimaryExecutionProfile;
import com.voltcanary.aiagent.trace.AssistantTrace;
import com.voltcanary.common.security.UserRole;
import com.voltcanary.common.test.LanguageFixtures;
import com.voltcanary.common.web.JacksonRestClients;
import io.micrometer.observation.ObservationRegistry;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;

/** Pins the text that reaches the model, the reviews and the journal of the assistant. */
class GeneratedOutputTest {

    private static final String AUTHORIZATION = "Bearer current";
    private static final AuthenticatedUser USER = new AuthenticatedUser(
        id(1),
        "fixture@example.invalid",
        UserRole.USER
    );
    private static final Scope OWNER = new Scope(id(1), id(2));
    private static final String DEVICE = id(3).toString();
    private static final String OTHER_DEVICE = id(4).toString();
    private static final String SOURCE = id(5).toString();
    private static final Instant CREATED = Instant.parse("2026-01-02T03:04:05Z");

    private final ObjectMapper mapper = new ObjectMapper().registerModule(new StableOrderModule());
    private final ProtocolValidator validator = new ProtocolValidator(mapper);

    private static UUID id(int number) {
        return UUID.fromString(FIXED_ID_PREFIX + "%012d".formatted(number));
    }

    @Test
    void skillPackages() throws Exception {
        var texts = new LinkedHashMap<String, String>();
        for (var skill : packages()) {
            String intent = skill.manifest().path("intentId").asText();
            var parts = new LinkedHashMap<String, Object>();
            parts.put("manifest", skill.manifest());
            parts.put("schemas", skill.schemas());
            parts.put("requires", skill.requires().stream().sorted().toList());
            parts.put("loaderSchemas", skill.loaderSchemas());
            parts.put("plannerFields", skill.plannerFields().stream().sorted().toList());
            texts.put(intent, canonical(parts));
        }
        GeneratedOutputDigests.verify("skill", texts);
    }

    @Test
    void skillPackagesKeepTheOrderOfIntentsAndParameters() {
        assertThat(packages())
            .extracting(skill -> skill.manifest().path("intentId").asText())
            .startsWith(Arrays.stream(AgentTool.values()).map(Enum::name).toArray(String[]::new))
            .endsWith(DashboardSkillContract.REFINE, DeviceGroupSkill.INTENT);
        var device = packages()
            .stream()
            .filter(skill ->
                AgentTool.CREATE_DEVICE.name().equals(skill.manifest().path("intentId").asText())
            )
            .findFirst()
            .orElseThrow();
        var fields = new ArrayList<String>();
        device
            .schemas()
            .get("CREATE_DEVICE:input:1")
            .path("properties")
            .fieldNames()
            .forEachRemaining(fields::add);
        assertThat(fields).startsWith("name", "type", "locationId", "manufacturer", "model");
        assertThat(device.schemas().get("CREATE_DEVICE:command:1").path("required"))
            .extracting(JsonNode::asText)
            .containsExactly("name", "type");
    }

    private List<SkillRegistry.Package> packages() {
        var loaders = new ArrayList<ScopedDomainContextLoaders.Definition>();
        var ids = new ArrayList<>(DashboardSkillContract.loaderIds().stream().sorted().toList());
        ids.add("locations.list");
        ids.add(PrivateKnowledgeSearchLoader.ID);
        ids.add(PrivateKnowledgeSearchLoader.RESOLVE);
        ids.add(NativeSourceCaptureLoader.ID);
        for (String loader : ids) {
            loaders.add(
                new ScopedDomainContextLoaders.Definition(
                    loader,
                    loader + ":fixture:1",
                    mapper.createObjectNode().put("type", "object").put("title", loader),
                    null
                )
            );
        }
        return PrimarySkillPackages.build(mapper, validator, loaders);
    }

    @Test
    void modelRequests() throws Exception {
        var registry = new SkillRegistry(validator, packages());
        var texts = new LinkedHashMap<String, String>();
        var refine = refineRequest();
        var create = refineRequest();
        create.put("intentId", DashboardSkillContract.CREATE);
        var discovery = create.deepCopy();
        ((ObjectNode) discovery.at("/loadResults/1/data/context")).remove("dashboardDataChoices");
        var device = refineRequest();
        device.put("intentId", AgentTool.CREATE_DEVICE.name());
        var planner = mapper
            .createObjectNode()
            .put("kind", "planner.request")
            .put("message", "Add a pump");
        var assignment = mapper
            .createObjectNode()
            .put("kind", "consultation.assignment")
            .put("question", "Which name fits?")
            .put("instructions", "Only assess supplied metadata.");
        for (var mode : ModelOutputMode.values()) {
            texts.put(
                "refine." + mode,
                transport().serialize(refine, response(registry, refine), mode)
            );
            texts.put(
                "create." + mode,
                transport().serialize(create, response(registry, create), mode)
            );
            texts.put(
                "discovery." + mode,
                transport().serialize(discovery, response(registry, discovery), mode)
            );
            texts.put(
                "device." + mode,
                transport().serialize(device, response(registry, device), mode)
            );
            texts.put(
                "assessment." + mode,
                transport().serialize(refine, validator.projection("assessmentResponse"), mode)
            );
            texts.put(
                "planner." + mode,
                transport().serialize(planner, validator.projection("plannerResponse"), mode)
            );
            texts.put(
                "consultation." + mode,
                transport().serialize(
                    assignment,
                    mapper.createObjectNode().put("type", "object"),
                    mode
                )
            );
            texts.put(
                "refineCorrection." + mode,
                transport().serializeCorrection(
                    refine,
                    response(registry, refine),
                    mode,
                    rejectedStep()
                )
            );
            texts.put(
                "createCorrection." + mode,
                transport().serializeCorrection(
                    create,
                    response(registry, create),
                    mode,
                    rejectedStep()
                )
            );
            texts.put(
                "plannerCorrection." + mode,
                transport().serializeCorrection(
                    planner,
                    validator.projection("plannerResponse"),
                    mode,
                    new ModelProposalRejected(
                        mapper.createObjectNode().put("decision", "CONTINUE"),
                        "targetStepId is unknown"
                    )
                )
            );
        }
        GeneratedOutputDigests.verify("request", texts);
    }

    private PrimaryModelTransport transport() {
        return new PrimaryModelTransport(mapper, selected(), USER, null);
    }

    private JsonNode response(SkillRegistry registry, JsonNode request) throws Exception {
        String intent = request.path("intentId").asText();
        return mapper.readTree(
            canonical(registry.responseProjection(intent, Set.of(intent), Set.of()))
        );
    }

    private ModelProposalRejected rejectedStep() {
        var proposal = mapper.createObjectNode().put("outcome", "PREPARED").put("unexpected", true);
        proposal
            .withObject("/command/payload")
            .putArray("operations")
            .addObject()
            .put("op", "rename_dashboard")
            .put("title", "Pump room");
        return new ModelProposalRejected(proposal, "Unknown field: unexpected");
    }

    private ObjectNode refineRequest() throws Exception {
        var request = (ObjectNode) mapper.readTree(
            LanguageFixtures.text(
                "ai-agent-service-ru-fixtures",
                "PrimaryPromptProjectionTest.sample2"
            )
        );
        var action = request.withObject("/loadResults/0/data/actions/0");
        action.set(
            "currentWidgetInventory",
            CurrentWidgetInventory.from(mapper, action.path("parameters"))
        );
        request.putObject("instructions").put("text", "selected skill");
        var contract = request.putObject("contract").put("trustPolicy", "DUPLICATE_TRUST");
        contract.putObject("inputSchema").put("description", "INPUT_FIELDS");
        contract.putArray("parameterRules").add("QUESTION_POLICY");
        contract.putObject("resolvedInputs").put("deviceId", "confirmed-device");
        contract.putArray("bindings").add("confirmed-binding");
        return request;
    }

    private AiResolvedModel selected() {
        var provider = new AiModelProvider();
        provider.setId(id(10));
        provider.setProviderType(AiModelProviderType.OPENAI);
        provider.setBaseUrl("http://models");
        var config = new AiModelConfig();
        config.setId(id(11));
        config.setModelId("pinned-fixture");
        config.setMaxOutputTokens(4000);
        config.setTimeoutMs(20000);
        config.setTemperature(new BigDecimal("0.2"));
        config.setTopP(new BigDecimal("0.9"));
        return new AiResolvedModel(provider, config, "unused");
    }

    @Test
    void routingPolicyAndItsVersion() throws Exception {
        var names = List.of(
            AgentTool.CREATE_DEVICE.name(),
            AgentTool.CREATE_DATA_SOURCE.name(),
            DashboardSkillContract.REFINE
        );
        var registry = mock(SkillRegistry.class);
        when(registry.catalogue(any(), any())).thenAnswer(call -> {
            Set<String> authorized = call.getArgument(0);
            return names
                .stream()
                .filter(authorized::contains)
                .map(name ->
                    new AssistantProtocol.IntentSummary(name, "", List.of(), List.of(), List.of())
                )
                .toList();
        });
        when(registry.versionDigest(any(), any())).thenAnswer(
            call -> "registry:" + call.<Set<String>>getArgument(0).stream().sorted().toList()
        );
        var authority = mock(AuthorizedPlanningContext.class);
        var domain = mock(PrimaryDomain.class);
        when(domain.capabilities(any())).thenReturn(Set.of("fixture.capability"));
        var catalogue = new WidgetCatalogueSearch(mapper, null);
        var plans = mock(IntentPlanStore.class);
        var ledger = mock(AttemptLedger.class);
        var traces = mock(AssistantTraces.class);
        var runner = mock(AgentGraphRunner.class);
        var loading = mock(ContextLoading.class);
        var clock = Clock.systemUTC();
        var requestsBySession = new PrimaryTurnRequests(
            mapper,
            validator,
            registry,
            plans,
            loading,
            ledger,
            mock(DialogueContext.class),
            mock(ConfirmedContext.class),
            clock
        );
        var connections = new PrimaryModelConnections(
            mapper,
            validator,
            mock(AiModelResolver.class),
            mock(AiAgentModelRunRecorder.class),
            catalogue,
            ObservationRegistry.NOOP
        );
        var routes = new PrimaryModelRoutes(
            mapper,
            registry,
            new PlannerProposalCheck(mapper, validator, registry, plans),
            domain
        );
        var calls = new RoutedModelCalls(mapper, validator, registry, ledger, traces, clock);
        var texts = new LinkedHashMap<String, String>();
        for (var profile : PrimaryExecutionProfile.values()) {
            for (boolean hsl : new boolean[] { false, true }) {
                when(authority.hslSourceAvailable()).thenReturn(hsl);
                var policies = new ArrayList<AssistantProtocol.RoutingPolicy>();
                PrimaryRuntime.Engine engine;
                try (
                    var requests = mockConstruction(StepContextLoads.class, (built, context) ->
                        context
                            .arguments()
                            .stream()
                            .filter(AssistantProtocol.RoutingPolicy.class::isInstance)
                            .map(AssistantProtocol.RoutingPolicy.class::cast)
                            .forEach(policies::add)
                    )
                ) {
                    engine = new PrimaryRuntime(
                        new PrimarySessionRouting(registry, domain, authority, profile, catalogue),
                        connections,
                        new PrimarySessionModels(
                            calls,
                            requestsBySession,
                            routes,
                            plans,
                            validator,
                            profile,
                            runner,
                            clock
                        ),
                        mock(PrimaryNameConsultation.class),
                        new PrimaryCommandReviews(mapper, domain, profile, traces),
                        mock(IntentOrchestrations.class),
                        mock(IntentPlanActions.class),
                        runner
                    ).engine(
                        new OrchestrationPorts.Session(USER, OWNER, AUTHORIZATION),
                        selected()
                    );
                    assertThat(requests.constructed()).hasSize(1);
                }
                var offered = hsl
                    ? names
                    : List.of(AgentTool.CREATE_DEVICE.name(), DashboardSkillContract.REFINE);
                assertThat(engine.policyId()).isEqualTo("primary-" + id(11));
                assertThat(engine.skills().authorized()).containsExactlyInAnyOrderElementsOf(
                    offered
                );
                assertThat(engine.skills().capabilities()).containsExactly("fixture.capability");
                assertThat(engine.policyVersion()).isEqualTo(
                    SkillRegistry.digest(
                        String.join(
                            ":",
                            "pinned-fixture",
                            "http://models",
                            "4000",
                            "20000",
                            "0.2",
                            "0.9",
                            profile.toString(),
                            PrimaryOutputCapabilities.mode(selected()).toString(),
                            StrictOutputProjection.VERSION,
                            PrimaryPlannerGuide.VERSION,
                            DashboardAssessmentGuide.VERSION,
                            NameConsultation.VERSION,
                            SkillRegistry.digest(BoundedSkillRequests.TRUST_POLICY),
                            PrimaryPromptProjection.VERSION,
                            PrimaryPlannerProjection.VERSION,
                            catalogue.identity(),
                            "registry:" + offered.stream().sorted().toList()
                        )
                    ).substring(0, 20)
                );
                assertThat(policies).hasSize(1);
                var policy = (ObjectNode) mapper.valueToTree(policies.getFirst());
                assertThat(policy.path("policyVersion").asText()).isEqualTo(engine.policyVersion());
                policy.remove("policyVersion");
                texts.put(profile + (hsl ? ".hsl" : ".ordinary"), policy.toString());
            }
        }
        GeneratedOutputDigests.verify("routing", texts);
    }

    @Test
    void dashboardPlanningContext() throws Exception {
        var texts = new LinkedHashMap<String, String>();
        for (boolean operations : new boolean[] { false, true }) {
            texts.put("selected." + operations, enriched(operations, true));
            texts.put("catalogue." + operations, enriched(operations, false));
        }
        GeneratedOutputDigests.verify("context", texts);
    }

    private String enriched(boolean operations, boolean selected) {
        var properties = properties();
        properties.setDashboardOperationsEnabled(operations);
        var builder = JacksonRestClients.builder();
        var server = MockRestServiceServer.bindTo(builder).build();
        respond(
            server,
            "http://dashboards/dashboard-templates",
            """
            [{"id":"hidden","title":"Hidden","version":1,"available":false},
             {"id":"cooling","title":"Cooling","version":3,"available":true,"period":"LAST_24_HOURS",
              "panels":[{"key":"t","type":"latest-value","title":"Temperature","metric":"temperatureC","unit":"C","x":1}]}]
            """
        );
        respond(
            server,
            "http://dashboards/dashboards/composition/widget-types",
            """
            [{"type":"vehicle-map","title":"Map","description":"Recorded movement","typeVersion":2,
              "units":["m"],"maxRows":50,"timeBasis":"INTERVAL","visualizations":["map"],"reducers":["LAST"],
              "capabilities":{"version":4,"dataKind":"VEHICLE","valueTypes":["number"],
                "visualizationValueTypes":{"map":["number","string"]},
                "binding":{"modes":["FIXED"],"maxDevices":3,"sourceRequired":true,"metricRequired":false},
                "settings":[{"key":"notices","type":"BOOLEAN","label":"Notices","labelKey":"a.b","groupKey":"c",
                  "defaultValue":true,"choices":[{"value":"true","label":"Shown","labelKey":"d"}]},
                  {"key":"size","type":"TEXT","label":"Size","choices":[]}],
                "settingsSchema":{"type":"object","properties":{"notices":{"type":"boolean"}}}}},
             {"type":"text","title":"Text","description":"Free text","visualizations":[],"reducers":[],
              "capabilities":{"settings":[]}}]
            """
        );
        var input = new LinkedHashMap<String, Object>();
        input.put("dashboardTurnId", "turn-7");
        input.put("conversationSelection", Map.of("widget", "w"));
        input.put("pendingDashboardChangeIds", List.of("change-1"));
        input.put("originalDashboardRequest", "dashboard for the pump");
        input.put("priorSuggestedValues", Map.of("name", "Pump room"));
        input.put("dashboardReviewVersions", List.of(1, 2));
        input.put(
            "previousDashboardIntent",
            Map.of(
                "name",
                "Pump room",
                "templateId",
                "cooling",
                "deviceIds",
                List.of(DEVICE, id(90).toString()),
                "widgets",
                List.of(
                    Map.of(
                        "key",
                        "w",
                        "type",
                        "vehicle-map",
                        "internal",
                        "dropped",
                        "deviceIds",
                        List.of(DEVICE),
                        "sourceId",
                        SOURCE
                    )
                )
            )
        );
        if (selected) {
            input.put("deviceIds", List.of(DEVICE, OTHER_DEVICE));
            for (String device : List.of(DEVICE, OTHER_DEVICE)) {
                respond(
                    server,
                    "http://devices/devices/" + device,
                    "{\"id\":\"" + device + "\",\"name\":\"Bus\",\"type\":\"VEHICLE\"}"
                );
            }
            respond(
                server,
                "http://devices/devices/" + DEVICE + "/data-sources",
                "[{\"id\":\"" +
                    SOURCE +
                    "\",\"sourceType\":\"SENSOR\"},{\"id\":\"off\",\"enabled\":false}," +
                    "{\"id\":\"paused\",\"status\":\"PAUSED\"}]"
            );
            respond(server, "http://devices/devices/" + OTHER_DEVICE + "/data-sources", "[]");
            respond(
                server,
                "http://dashboards/dashboards/composition/capabilities",
                """
                {"snapshotId":"current","diagnostics":[],"choices":[
                  {"choiceId":"power","deviceId":"%1$s","family":"REGISTERED_NUMERIC_METRIC","key":"activePowerW",
                   "label":"Power","valueType":"number","unit":"W","views":[]},
                  {"choiceId":"speed","deviceId":"%1$s","family":"RECORDED_VEHICLE_FIELD","key":"spd","label":"Speed",
                   "valueType":"number","unit":"m/s","sourceId":"%2$s","externalSourceId":"HSL","views":[]}]}
                """.formatted(DEVICE, SOURCE)
            );
        } else {
            respond(
                server,
                "http://devices/devices?status=ACTIVE&limit=100&offset=0",
                "[{\"id\":\"" + DEVICE + "\",\"name\":\"Bus\",\"type\":\"VEHICLE\"}]"
            );
        }
        var base = new Prepared(
            OWNER,
            Map.of(
                "name",
                "Pump room",
                "priorAssistantQuestion",
                "Which pump?",
                "clarificationAnswers",
                List.of("the first")
            ),
            List.of(new ResourceRef("older-ref", PlanningResourceKind.DEVICE, DEVICE, Map.of()))
        );
        var events = new ArrayList<Object>();
        Prepared prepared;
        try (var trace = trace(events)) {
            prepared = new DashboardPlanningContext(
                properties,
                builder,
                new PlanningInputGuard(),
                mapper
            ).enrich(base, input, AUTHORIZATION);
        }
        server.verify();
        return described(Map.of("prepared", prepared, "events", events));
    }

    private static void respond(MockRestServiceServer server, String url, String body) {
        server.expect(requestTo(url)).andRespond(withSuccess(body, MediaType.APPLICATION_JSON));
    }

    private static AiAgentProperties properties() {
        var properties = new AiAgentProperties();
        properties.getServices().setDashboardBaseUrl("http://dashboards");
        properties.getServices().setDeviceBaseUrl("http://devices");
        return properties;
    }

    private static AssistantTrace.Session trace(List<Object> events) {
        AssistantTraceRecorder recorder = (
            correlation,
            attempt,
            stage,
            status,
            code,
            duration,
            details
        ) -> events.add(Arrays.asList(stage, status, code, details));
        return AssistantTrace.open(
            recorder,
            new AssistantTraceRecorder.Correlation(OWNER, id(20), id(21), id(22), id(23))
        );
    }

    private static String described(Object value) {
        return withoutRandomIds(canonical(value));
    }

    @Test
    void dashboardFromATemplate() throws Exception {
        var texts = new LinkedHashMap<String, String>();
        var layout = List.of(Map.of("key", "t", "width", "HALF", "height", 6));
        var ordinary = templateIntent();
        texts.put("ready", template(ordinary, "dashboard \"Pump room\"", 1));
        ordinary.put("sourceRefs", List.of("source-ref"));
        ordinary.put("metricRefs", List.of("metric-ref"));
        ordinary.put("panelLayout", layout);
        texts.put("detailed", template(ordinary, "dashboard \"Pump room\"", 1));
        texts.put("rememberedName", template(ordinary, "dashboard for pumps", 1));
        texts.put(
            "foreignResource",
            template(ordinary, "dashboard \"Pump room\" for " + UUID.randomUUID(), 0)
        );
        var changed = templateIntent();
        changed.put("templateVersion", 9);
        texts.put("otherVersion", template(changed, "dashboard \"Pump room\"", 0));
        changed = templateIntent();
        changed.put("deviceRefs", List.of("unknown"));
        texts.put("unknownDevice", template(changed, "dashboard \"Pump room\"", 0));
        changed = templateIntent();
        changed.put("panelLayout", List.of(Map.of("key", "t", "width", "HUGE")));
        texts.put("invalidLayout", template(changed, "dashboard \"Pump room\"", 0));
        changed = templateIntent();
        changed.put("unknown", true);
        texts.put("unknownField", template(changed, "dashboard \"Pump room\"", 0));
        texts.put("empty", described(compile(plan("dashboard", List.of()), Map.of(), 0)));
        GeneratedOutputDigests.verify("template", texts);
    }

    private static Map<String, Object> templateIntent() {
        var intent = new LinkedHashMap<String, Object>();
        intent.put("name", "Pump room");
        intent.put("templateRef", "template-ref");
        intent.put("templateVersion", 3);
        intent.put("deviceRefs", List.of("device-ref"));
        return intent;
    }

    private String template(Map<String, Object> intent, String message, int requests) {
        return described(
            compile(plan(message, List.of(dashboard(intent))), Map.of("name", "Other"), requests)
        );
    }

    private AgentPlan compile(AgentPlan plan, Map<String, Object> context, int requests) {
        var builder = JacksonRestClients.builder();
        var server = MockRestServiceServer.bindTo(builder).build();
        for (int request = 0; request < requests; request++) {
            respond(
                server,
                "http://dashboards/dashboard-templates/cooling/prepare",
                """
                {"status":"READY","digest":"prepared-digest",
                 "definition":{"widgets":[{"title":"Temperature"},{"title":"Power"}],"defaultContext":{"time":{"preset":"LAST_24_HOURS"}}},
                 "devices":[{"id":"%s","sourceIds":["%s"]}]}
                """.formatted(DEVICE, SOURCE)
            );
        }
        var compiled = new DashboardCreationCompiler(properties(), builder, mapper).compile(
            plan,
            new Prepared(OWNER, context, resources()),
            true,
            AUTHORIZATION
        );
        server.verify();
        return compiled;
    }

    private static List<ResourceRef> resources() {
        return List.of(
            new ResourceRef(
                "template-ref",
                PlanningResourceKind.TEMPLATE,
                "cooling",
                Map.of("name", "Cooling", "version", 3, "panels", List.of(Map.of("key", "t")))
            ),
            new ResourceRef(
                "device-ref",
                PlanningResourceKind.DEVICE,
                DEVICE,
                Map.of("name", "Pump")
            ),
            new ResourceRef(
                "source-ref",
                PlanningResourceKind.SOURCE,
                SOURCE,
                Map.of("name", "SENSOR", "deviceId", DEVICE)
            ),
            new ResourceRef(
                "metric-ref",
                PlanningResourceKind.METRIC,
                "temperatureC",
                Map.of("name", "temperatureC")
            )
        );
    }

    private static AgentAction dashboard(Map<String, Object> parameters) {
        return new AgentAction(
            id(30),
            AgentTool.CREATE_DASHBOARD,
            "Draft",
            "Review",
            true,
            parameters
        );
    }

    private static AgentPlan plan(String message, List<AgentAction> actions) {
        return new AgentPlan(
            id(31),
            USER.userId(),
            message,
            "Draft",
            "Review",
            List.of(),
            actions,
            CREATED
        );
    }

    @Test
    void creationTaskJournal() throws Exception {
        var texts = new LinkedHashMap<String, String>();
        var rejected = new DashboardPreparationRejected("Unknown widget");
        texts.put("compiled", prepared(Map.of(), List.of()));
        texts.put("repaired", prepared(Map.of(), List.of(rejected)));
        texts.put(
            "rejected",
            prepared(
                Map.of("previousDashboardIntent", Map.of("name", "Old")),
                List.of(rejected, rejected, rejected)
            )
        );
        texts.put(
            "sourceChoice",
            prepared(
                Map.of("name", "Pump room"),
                List.of(new DashboardSourceChoiceRequired(sourceChoice("a"), sources()))
            )
        );
        texts.put("restored", restored(1));
        texts.put("kept", restored(0));
        texts.put("device", device());
        GeneratedOutputDigests.verify("task", texts);
    }

    private static Map<String, Object> sourceChoice(String source) {
        return Map.of(
            "deviceId",
            DEVICE,
            "family",
            "RECORDED_VEHICLE_FIELD",
            "key",
            "spd",
            "label",
            "Speed",
            "externalSourceId",
            source,
            "sourceChoiceLabel",
            "Source " + source,
            "requiresSourceChoice",
            true
        );
    }

    private static Prepared sources() {
        return new Prepared(
            OWNER,
            Map.of(),
            List.of(
                new ResourceRef("a", PlanningResourceKind.DASHBOARD_DATA, "a", sourceChoice("a")),
                new ResourceRef("b", PlanningResourceKind.DASHBOARD_DATA, "b", sourceChoice("b"))
            )
        );
    }

    private String prepared(Map<String, Object> context, List<RuntimeException> failures) {
        var compiler = mock(DashboardCreationCompiler.class);
        var remaining = new ArrayList<>(failures);
        when(compiler.explicitName(anyString(), any(), eq("Pump room"))).thenReturn(true);
        when(compiler.compile(any(), any(), anyBoolean(), anyString())).thenAnswer(call -> {
            if (!remaining.isEmpty()) {
                throw remaining.removeFirst();
            }
            return call.getArgument(0);
        });
        var action = dashboard(
            Map.of(
                "name",
                "Pump room",
                "sourceBindings",
                List.of(Map.of("deviceId", DEVICE, "sourceId", id(40).toString()))
            )
        );
        return planned(
            plan("dashboard", List.of(action)),
            context,
            compiler,
            Map.of("taskKind", "DASHBOARD"),
            true
        );
    }

    private String restored(int steps) {
        var operation =
            steps == 0
                ? Map.of("op", "keep_review", "id", "keep")
                : Map.of("op", "restore_review", "id", "back", "restoreSteps", steps);
        var parameters = new LinkedHashMap<String, Object>();
        parameters.put("protocol", DashboardOperationProtocol.VERSION);
        parameters.put("operations", List.of(operation));
        return planned(
            plan("dashboard", List.of(dashboard(parameters))),
            Map.of(
                "dashboardPlanningProtocol",
                DashboardOperationProtocol.VERSION,
                "previousDashboardIntent",
                Map.of("name", "Old", "widgets", List.of()),
                "dashboardReviewVersions",
                List.of(1, 2, 3)
            ),
            mock(DashboardCreationCompiler.class),
            Map.of("taskKind", "DASHBOARD"),
            true
        );
    }

    private String device() {
        var action = new AgentAction(
            id(30),
            AgentTool.CREATE_DEVICE,
            "Device",
            "Review",
            true,
            Map.of("name", "Pump", "type", "PUMP")
        );
        return planned(
            plan("add a pump", List.of(action)),
            Map.of("name", "Pump"),
            mock(DashboardCreationCompiler.class),
            Map.of("originalDeviceRequest", "add a pump"),
            false
        );
    }

    private String planned(
        AgentPlan answer,
        Map<String, Object> context,
        DashboardCreationCompiler compiler,
        Map<String, Object> input,
        boolean dashboard
    ) {
        var planner = mock(ActionPlanner.class);
        var contexts = mock(AuthorizedPlanningContext.class);
        var catalogue = mock(DashboardPlanningContext.class);
        var devices = mock(DeviceCreationCompiler.class);
        var asked = new ArrayList<Object>();
        var base = new Prepared(OWNER, context, resources());
        when(contexts.prepare(any(), anyString(), anyString(), anyMap())).thenAnswer(call -> {
            asked.add(call.getArgument(3));
            return base;
        });
        when(catalogue.enrich(any(), anyMap(), anyString())).thenReturn(base);
        when(planner.plan(any(), anyString(), anyMap(), any(), any())).thenAnswer(call -> {
            asked.add(call.getArgument(2));
            return answer;
        });
        when(devices.compile(any(), any())).thenAnswer(call -> call.getArgument(0));
        when(devices.duplicateReview(any(), anyBoolean())).thenAnswer(call -> call.getArgument(0));
        if (!dashboard) {
            when(compiler.compile(any(), any(), eq(false), anyString())).thenAnswer(call ->
                call.getArgument(0)
            );
        }
        var events = new ArrayList<Object>();
        var names = new ArrayList<String>();
        CreationTaskPlanning.PreparedTask task;
        try (var trace = trace(events)) {
            task = new CreationTaskPlanning(
                planner,
                contexts,
                catalogue,
                devices,
                compiler,
                new PlanningInputGuard(),
                mapper
            ).prepare(
                USER,
                "message",
                input,
                null,
                null,
                AUTHORIZATION,
                plan -> new CreationTaskPlanning.PreparedTask(plan, base),
                names::add
            );
        }
        return described(
            Map.of(
                "plan",
                task.plan(),
                "context",
                task.context(),
                "asked",
                asked,
                "events",
                events,
                "names",
                names
            )
        );
    }
}
