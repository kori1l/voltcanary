package com.voltcanary.analytics.vcl.adapter;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.CALLS_REAL_METHODS;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockConstruction;
import static org.mockito.Mockito.mockStatic;

import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.voltcanary.analytics.vcl.CompilationBundle;
import com.voltcanary.analytics.vcl.RuleDeployment;
import com.voltcanary.analytics.vcl.RuleDeploymentState;
import com.voltcanary.analytics.vcl.RuleStartCheckpoint;
import com.voltcanary.analytics.vcl.SpatialFeatureSnapshot;
import com.voltcanary.vcl.VclCompilation;
import com.voltcanary.vcl.VclCompiler;
import com.voltcanary.vcl.VclDatasetDescription;
import com.voltcanary.vcl.VclDocument;
import java.io.IOException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Supplier;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.mockito.MockedConstruction;

/** Pins which owner inputs a worker reads again for a reviewed start, and in which order. */
class WorkerStartCheckpointsTest {

    private static final String TRANSCRIPTS = "/vcl/worker-start.txt";
    private static final String BUNDLE = "b".repeat(64);
    private static final String CHECKPOINT = "c".repeat(64);
    private static final String DOCUMENT = "d".repeat(64);
    private static final Instant BOUNDARY = Instant.parse("2026-01-02T00:00:00Z");
    private static final long BUDGET = 100;
    private static final int MAX_TARGETS = 16;
    private static final String CANONICAL_DOCUMENT = """
    {"language":"VCL/1","kind":"RULE","spec":{"ruleId":"00000000-0000-4000-8000-000000000012","revision":1,
    "name":"Worker guard","executionGrantId":"00000000-0000-4000-8000-000000000015",
    "coverage":{"maxGapUs":"2000000","onUnknown":"UNKNOWN"},
    "decimalPolicy":{"precision":38,"scale":6,"rounding":"REJECT"},
    "nodes":[{"id":"source","method":"read_stream","inputs":{},
    "config":{"bindingId":"00000000-0000-4000-8000-000000000020","schemaRevision":1}},
    {"id":"condition","method":"sustained","inputs":{"events":"source"},"config":{
    "subjectFieldId":"00000000-0000-4000-8000-000000000001","predicate":{"op":"FIELD","fieldId":"00000000-0000-4000-8000-000000000002"},
    "minimumDurationUs":"1000000","maxGapUs":"2000000"}},
    {"id":"alert","method":"emit_alert","inputs":{"decisions":"condition"},"config":{
    "severity":"WARNING","dedup":"RULE_SUBJECT_OCCURRENCE","evidencePolicyId":"00000000-0000-4000-8000-000000000080"}}],
    "terminal":"alert","timing":{"allowedLatenessUs":"1000000",
    "maxFutureSkewUs":"1000000","idleTimeoutUs":"5000000"}}}
    """;

    enum Entry {
        RESTORE,
        REFERENCES,
        ACKNOWLEDGE,
    }

    enum Rule {
        WINDOW,
        INTERVAL,
        WINDOW_AND_INTERVAL,
        SESSION,
    }

    enum Change {
        NONE,
        TWO_SOURCES,
        TWO_DATASETS,
        TWO_CIRCLES,
        NO_LOOKUPS,
        BUNDLE_DIGEST,
        DOCUMENT_DIGEST,
        BOUNDARY_MOVED,
        RECIPE_CHECKPOINT,
        CUTS_OF_OTHER_SOURCE,
        NO_SOURCE,
        TOO_MANY_SOURCES,
        TOO_MANY_DATASETS,
        TWO_POLICIES,
        NO_POLICY,
        JOURNAL_OVER_BUDGET,
        PREPARED_CHECKPOINT,
        DEPLOYMENT_MOVED,
    }

    private final CallTranscript transcript = new CallTranscript();
    private final JdbcRuleDeployments deployments = transcript.collaborator(
        JdbcRuleDeployments.class,
        "deployments"
    );
    private final WorkerSourceCaptureSnapshots captures = transcript.collaborator(
        WorkerSourceCaptureSnapshots.class,
        "captures"
    );
    private final WorkerSourceCaptureReads metadata = transcript.collaborator(
        WorkerSourceCaptureReads.class,
        "metadata"
    );
    private final WorkerDatasetAsOfReads references = transcript.collaborator(
        WorkerDatasetAsOfReads.class,
        "references"
    );
    private final WorkerGrantReads grants = transcript.collaborator(
        WorkerGrantReads.class,
        "grants"
    );
    private final WorkerPolicyReads policies = transcript.collaborator(
        WorkerPolicyReads.class,
        "policies"
    );
    private final WorkerCircleReads circles = transcript.collaborator(
        WorkerCircleReads.class,
        "circles"
    );
    private final CompilationBundle bundle = transcript.collaborator(
        CompilationBundle.class,
        "bundle"
    );
    private final RuleStartCheckpoint checkpoint = transcript.collaborator(
        RuleStartCheckpoint.class,
        "checkpoint"
    );
    private final VclCompiler compiler = transcript.collaborator(VclCompiler.class, "compiler");
    private final WorkerStartCheckpoints starts = new WorkerStartCheckpoints(
        deployments,
        captures,
        metadata,
        references,
        grants,
        policies,
        transcript.collaborator(NativeAsOfOwner.class, "asOf"),
        circles
    );

    private boolean prepared;

    static Set<String> scenarios() throws IOException {
        return CallTranscript.recorded(TRANSCRIPTS).keySet();
    }

    @ParameterizedTest
    @MethodSource("scenarios")
    void keepsReadsAndChecksInOrder(String scenario) throws IOException {
        assertEquals(CallTranscript.recorded(TRANSCRIPTS).get(scenario), run(scenario));
    }

    private String run(String scenario) {
        var parts = scenario.split("/");
        var entry = Entry.valueOf(parts[0]);
        var change = Change.valueOf(parts[2]);
        var deployment = deployment(entry);
        transcript.name(deployment, "deployment");
        stubBundle(Rule.valueOf(parts[1]), change);
        stubOwners(change, deployment);
        var lookups = mock(RulePreparedLookups.class, "lookups");
        var compilation = mock(VclCompilation.class, "compilation");
        doReturn(compilation).when(lookups).compilation();
        try (
            var preparations = mockStatic(RuleCompilationSnapshots.class, CALLS_REAL_METHODS);
            var snapshots = recorded(RuleCompilationSnapshot.class);
            var datasets = recorded(NativeDatasetSnapshot.class);
            var grantSnapshots = recorded(AutomationGrantSnapshot.class);
            var policySnapshots = recorded(EvidencePolicySnapshot.class);
            var plans = mockConstruction(RuleEvaluatorPlans.class, (mock, context) ->
                doAnswer(call -> {
                    call.<Supplier<List<SpatialFeatureSnapshot>>>getArgument(3).get();
                    return "p".repeat(64);
                })
                    .when(mock)
                    .digest(any(), any(), any(), any(), any())
            )
        ) {
            preparations
                .when(() ->
                    RuleCompilationSnapshots.prepareStart(
                        any(),
                        any(),
                        any(),
                        any(),
                        any(),
                        any(),
                        any(),
                        any()
                    )
                )
                .thenAnswer(call -> {
                    transcript.note("prepareStart", call.getArguments());
                    prepared = true;
                    return new RuleCompilationSnapshots.PreparedStart(
                        checkpoint,
                        change == Change.NO_LOOKUPS ? null : lookups,
                        compilation
                    );
                });
            return transcript.of(() -> start(entry, deployment));
        }
    }

    private void start(Entry entry, RuleDeployment deployment) {
        switch (entry) {
            case RESTORE -> transcript.note(
                "restored",
                starts.restore(deployment.account(), deployment.epoch(), compiler, BUDGET)
            );
            case REFERENCES -> transcript.note(
                "restored",
                starts.restoreWindowReferences(deployment, compiler)
            );
            case ACKNOWLEDGE -> starts.acknowledge(deployment, compiler);
        }
    }

    /** Notes the constructor arguments and calls the refresh function that they contain. */
    private <T> MockedConstruction<T> recorded(Class<T> type) {
        return mockConstruction(type, (mock, context) -> {
            transcript.note(
                "new " + type.getSimpleName(),
                context.arguments().stream().map(WorkerStartCheckpointsTest::comparable).toArray()
            );
            for (var argument : context.arguments()) {
                if (argument instanceof Supplier<?> refresh) {
                    refresh.get();
                }
            }
        });
    }

    private static Object comparable(Object argument) {
        if (argument instanceof VclDocument document) {
            return document.spec().path("ruleId");
        }
        if (argument instanceof Map<?, ?> inputs) {
            return List.copyOf(inputs.keySet());
        }
        return argument;
    }

    private void stubBundle(Rule rule, Change change) {
        var compilation = JsonNodeFactory.instance
            .objectNode()
            .put("documentDigest", change == Change.DOCUMENT_DIGEST ? BUNDLE : DOCUMENT)
            .put("canonicalDocument", CANONICAL_DOCUMENT);
        var graph = compilation.putArray("graph");
        for (int index = 0; index < sources(change); index++) {
            node(graph.addObject(), "read_stream", "read" + index)
                .put("bindingId", id(20 + index).toString())
                .put("schemaRevision", 2);
        }
        int datasets = switch (change) {
            case TWO_DATASETS -> 2;
            case TOO_MANY_DATASETS -> MAX_TARGETS + 1;
            default -> 1;
        };
        for (int index = 0; index < datasets; index++) {
            node(graph.addObject(), "lookup_asof", "lookup" + index)
                .putObject("target")
                .put("datasetId", id(50 + index).toString())
                .put("schemaRevision", 3);
        }
        int alerts = switch (change) {
            case NO_POLICY -> 0;
            case TWO_POLICIES -> 2;
            default -> 1;
        };
        for (int index = 0; index < alerts; index++) {
            node(graph.addObject(), "emit_alert", "alert" + index).put(
                "evidencePolicyId",
                id(80 + index).toString()
            );
        }
        if (rule == Rule.WINDOW || rule == Rule.WINDOW_AND_INTERVAL) {
            node(graph.addObject(), "window_aggregate", "window");
        }
        if (rule == Rule.INTERVAL || rule == Rule.WINDOW_AND_INTERVAL) {
            node(graph.addObject(), "interval_union_window", "interval");
        }
        var payload = JsonNodeFactory.instance.objectNode();
        payload.set("compilation", compilation);
        var pins = payload
            .putObject("ownerValidation")
            .putObject("execution")
            .putArray("resourceRevisions");
        pins.addObject().put("kind", "EXECUTION_GRANT").put("id", id(90).toString());
        int spatial = change == Change.TWO_CIRCLES ? 2 : 1;
        for (int index = 0; rule == Rule.SESSION && index < spatial; index++) {
            pins.addObject()
                .put("kind", "SPATIAL_FEATURE")
                .put("id", id(95 + index).toString())
                .put("revision", 4);
        }
        doReturn(payload).when(bundle).json();
        doReturn(change == Change.BUNDLE_DIGEST ? DOCUMENT : BUNDLE)
            .when(bundle)
            .digest();
        doReturn(bundle).when(deployments).storedBundle(any());
    }

    private static int sources(Change change) {
        return switch (change) {
            case NO_SOURCE -> 0;
            case TWO_SOURCES -> 2;
            case TOO_MANY_SOURCES -> MAX_TARGETS + 1;
            default -> 1;
        };
    }

    private static ObjectNode node(ObjectNode node, String method, String id) {
        return node.put("id", id).put("method", method).putObject("config");
    }

    private void stubOwners(Change change, RuleDeployment deployment) {
        var cuts = new LinkedHashMap<
            SourceBindingSnapshots.Target,
            RuleStartCheckpoint.JournalCut
        >();
        var proofs = new ArrayList<RuleStartCheckpoint.SourceProof>();
        for (int index = 0; index < sources(change); index++) {
            var binding = id((change == Change.CUTS_OF_OTHER_SOURCE ? 30 : 20) + index);
            cuts.put(
                new SourceBindingSnapshots.Target(binding, 2),
                new RuleStartCheckpoint.JournalCut("9", "a".repeat(64))
            );
            proofs.add(new RuleStartCheckpoint.SourceProof(binding, 2, id(40 + index)));
        }
        var recipe = mock(RuleStartCheckpointRecipe.class);
        doReturn(
            new RuleStartCheckpointRecipe.Inputs(
                DOCUMENT,
                change == Change.RECIPE_CHECKPOINT ? BUNDLE : CHECKPOINT,
                BOUNDARY.minusSeconds(60),
                change == Change.BOUNDARY_MOVED ? BOUNDARY.plusSeconds(1) : BOUNDARY,
                cuts,
                proofs,
                Map.of()
            )
        )
            .when(recipe)
            .inputs();
        doReturn(recipe).when(deployments).readStartRecipe(any(), any());
        var journal = transcript.collaborator(SourceCaptureSnapshot.class, "journal");
        doReturn(change == Change.JOURNAL_OVER_BUDGET ? Long.MAX_VALUE : BUDGET / 2)
            .when(journal)
            .retainedObservationCount();
        doReturn(journal).when(captures).capture(any(), any(), any(), anyLong(), any());
        doReturn(transcript.collaborator(VclDatasetDescription.class, "dataset"))
            .when(metadata)
            .datasetDescription(any(), any(), any(), anyLong());
        doReturn(mock(NativeAsOfOwner.Transport.class, "transport"))
            .when(references)
            .transport(any(), any());
        doReturn(change == Change.PREPARED_CHECKPOINT ? BUNDLE : CHECKPOINT)
            .when(checkpoint)
            .digest();
        doAnswer(call ->
            change == Change.DEPLOYMENT_MOVED && prepared
                ? Optional.empty()
                : Optional.of(deployment)
        )
            .when(deployments)
            .find(any(), any());
        doAnswer(call -> {
            var current = mock(SpatialFeatureSnapshot.class);
            UUID zone = call.getArgument(1);
            doReturn(Map.of(zone, mock(SpatialFeatureSnapshot.Circle.class)))
                .when(current)
                .circles();
            return current;
        })
            .when(circles)
            .current(any(), any(), anyLong(), any());
    }

    private RuleDeployment deployment(Entry entry) {
        return new RuleDeployment(
            id(10),
            id(11),
            id(12),
            id(13),
            id(14),
            BUNDLE,
            id(15),
            entry == Entry.ACKNOWLEDGE
                ? RuleDeploymentState.ACTIVATING
                : RuleDeploymentState.ACTIVE,
            1,
            null,
            new RuleDeployment.CutoverStart(null, BOUNDARY, CHECKPOINT),
            null
        );
    }

    private static UUID id(long value) {
        return new UUID(0, value);
    }
}
