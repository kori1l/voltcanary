package com.voltcanary.aiagent.adapter;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.voltcanary.aiagent.orchestration.contract.AssistantProtocol.PlanSummary;
import com.voltcanary.aiagent.orchestration.contract.AssistantProtocol.PlanSummaryStepsItem;
import com.voltcanary.aiagent.orchestration.contract.BindingKind;
import com.voltcanary.aiagent.orchestration.contract.FocusOrigin;
import com.voltcanary.aiagent.orchestration.contract.GoalDisposition;
import com.voltcanary.aiagent.orchestration.contract.PlannerDecision;
import com.voltcanary.aiagent.orchestration.contract.ProtocolValidator;
import com.voltcanary.aiagent.orchestration.contract.StepStatus;
import com.voltcanary.aiagent.orchestration.plan.ConfirmedInputs;
import com.voltcanary.aiagent.orchestration.plan.IntentPlanGraph;
import com.voltcanary.aiagent.orchestration.routing.ModelProposalRejected;
import com.voltcanary.aiagent.service.DashboardSkillContract;
import com.voltcanary.aiagent.service.ExplicitDashboardLookup;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.StreamSupport;

/** Planner chooses scoped references; the server supplies resource identities and current source provenance. */
public final class PrimaryPlannerProjection {

    private static final int MIN_RESOURCE_REFERENCES = 1;
    private static final int MAX_RESOURCE_REFERENCES = 20;
    private static final int MAX_SCALAR_REFERENCES = 1;
    private static final int SINGLE_ACTIVE_REVIEW = 1;
    private static final int SINGLE_TARGET_FIELD = 1;
    private static final int SINGLE_TARGET_CHOICE = 1;
    private static final int SINGLE_TARGET_BINDING = 1;
    private static final int SINGLE_SELECTED_DEVICE = 1;
    private static final int EMPTY_PARAMETER_COUNT = 0;
    private static final Set<String> DASHBOARD_EDITS = Set.of(
        DashboardSkillContract.UPDATE,
        DashboardSkillContract.REFINE
    );
    private static final String DEFINITIONS_POINTER = "#/$defs/";
    private static final String CANONICAL_STEP_DEFINITION = "stepProposal";
    private static final String PROPOSED_STEP_DEFINITION = "proposedStep";

    public static final String VERSION = "planner-references-v20";
    public static final String GUIDANCE =
        "Planner wire contract " +
        VERSION +
        ": resource bindings use " +
        "{kind:resource_refs,refs:[resource1,...]} with exact resourceChoices[].ref values. " +
        "Use multiple refs only for deviceIds. Never output literal resource UUIDs. fact_ref uses only offered facts[].factId; a device UUID is not a fact ID. No facts means no fact_ref. step_output keeps its canonical shape. " +
        "Match factBindingTypes to the exact intent/field in inputBindingTypes. A dashboard-id fact cannot bind a device-id or array input. With an activeSubject, editing may use inputs:[]. " +
        "Each resource advertises bindingFields; an active dashboard review is the work subject, not a deviceId/sourceId binding. " +
        "The catalogue excludes unavailableIntents of the active subject. Use its requiredIntent for dashboard edits; an executed creation needs draft editing, not unexecuted-preview refinement. " +
        "An activeSubject without requiredIntent cannot be edited now. " +
        "activeSubject.origin=RECENT_RESULT is the last saved dashboard, offered for a follow-up edit. The user did not select it, so requests about anything else ignore it. " +
        "For each step use only inputKeys from that exact intent's catalogue entry. Use inputs:[] when no routing binding is needed. " +
        "New proposedGoals contain goalId and text only; the server attaches the current messageId. " +
        "Every step needs nonempty goalIds referencing retained goals or proposedGoals. " +
        "For AMEND, when replacing a step, copy every still-pending goalId from that step onto a replacement or another retained step. " +
        "A newly proposed goal cannot cover an existing pending goal by itself; use the exact existing goalId. " +
        "pendingGoalCoverage lists the existing covering steps for each pending goal. When superseding all covering steps, preserve that goalId on a replacement unless the user explicitly withdraws it. " +
        "supersessionImpact lists downstream steps that would also be superseded. Account for their pending goals and never replace a step if that would invalidate a performed dependent. " +
        "Executed steps and receipts remain immutable. In an active graph, AMEND can add a new step retaining executed prerequisites. With planSummary.steps empty use PLAN, supersedesStepIds:[] and dependsOn:[]; step IDs mentioned only in dialogue belong to historical plans. " +
        "ASK.missingFields may contain only intent or target for routing ambiguity. " +
        "Names, widget settings and other domain parameters belong to the selected skill, not planner questions.";
    private final ObjectMapper mapper;
    private final JsonNode request;
    private final JsonNode schema;
    private final PlanSummary planSummary;
    private final PlannerBindingScope bindingScope;
    private final boolean unresolvedDashboardTarget;
    private final Map<String, JsonNode> resources = new LinkedHashMap<>();

    public PrimaryPlannerProjection(
        ObjectMapper mapper,
        JsonNode request,
        JsonNode canonicalSchema
    ) {
        this(mapper, request, canonicalSchema, PlannerBindingScope.unscoped());
    }

    public PrimaryPlannerProjection(
        ObjectMapper mapper,
        JsonNode request,
        JsonNode canonicalSchema,
        PlannerBindingScope bindingScope
    ) {
        this.mapper = mapper;
        this.bindingScope = bindingScope;
        this.request = request.deepCopy();
        var summary = request.path("planSummary");
        PlanSummary parsedSummary = summary.isObject()
            ? mapper.convertValue(summary, PlanSummary.class)
            : null;
        this.planSummary = new PlanSummary(
            parsedSummary == null ? null : parsedSummary.planId(),
            parsedSummary == null ? null : parsedSummary.revision(),
            parsedSummary == null || parsedSummary.steps() == null
                ? List.of()
                : parsedSummary.steps(),
            parsedSummary == null || parsedSummary.goals() == null
                ? List.of()
                : parsedSummary.goals()
        );
        int index = 0;
        for (var choice : request.path("resourceChoices")) {
            resources.put("resource" + ++index, choice.deepCopy());
        }
        this.unresolvedDashboardTarget = resources
            .values()
            .stream()
            .anyMatch(ExplicitDashboardLookup::unresolved);
        var projected = canonicalSchema.<ObjectNode>deepCopy();
        var bindings = (ArrayNode) projected.at("/$defs/binding/oneOf");
        // Canonical literal is free JSON; planner resource identities must instead come from the scoped snapshot.
        for (int i = bindings.size() - 1; i >= 0; i--) {
            var branch = (ObjectNode) bindings.get(i);
            switch (BindingKind.fromWire(branch.at("/properties/kind/const").asText())) {
                case LITERAL -> bindings.remove(i);
                case FACT_REF -> {
                    var ids = mapper.createArrayNode();
                    for (var fact : request.path("facts")) {
                        if (fact.path("factId").isTextual()) {
                            ids.add(fact.path("factId"));
                        }
                    }
                    if (ids.isEmpty()) {
                        bindings.remove(i);
                    } else {
                        branch.put(
                            "description",
                            "Bind an existing receipt-backed fact using its exact offered factId; never a device UUID."
                        );
                        ((ObjectNode) branch.at("/properties/factId")).set("enum", ids);
                    }
                }
                case STEP_OUTPUT -> branch.put(
                    "description",
                    "Bind a named output of a prerequisite step. Include only kind, stepId and outputKey. " +
                        "The server adds the producer to dependsOn from this binding. " +
                        "A dashboard review already supplied as activeSubject is not a step output."
                );
                default -> {
                }
            }
        }
        if (
            resources
                .values()
                .stream()
                .anyMatch(choice -> !bindingFields(choice).isEmpty())
        ) {
            var reference = bindings
                .addObject()
                .put("type", "object")
                .put("additionalProperties", false);
            reference.put(
                "description",
                "Bind an existing resource from resourceChoices. Include only kind and refs, " +
                    "where refs is an array of exact offered resource references. The input field belongs outside binding."
            );
            reference.putArray("required").add("kind").add("refs");
            var properties = reference.putObject("properties");
            properties.putObject("kind").put("const", PlannerBindingKind.RESOURCE_REFS.wireValue());
            var refs = properties
                .putObject("refs")
                .put("type", "array")
                .put("minItems", MIN_RESOURCE_REFERENCES)
                .put("maxItems", MAX_RESOURCE_REFERENCES)
                .put("uniqueItems", true);
            var values = refs.putObject("items").put("type", "string").putArray("enum");
            resources.forEach((ref, choice) -> {
                if (!bindingFields(choice).isEmpty()) {
                    values.add(ref);
                }
            });
        }
        restrictInputReferences(projected);
        var dependencies = (ObjectNode) projected.at("/$defs/stepProposal/properties/dependsOn");
        dependencies.put(
            "description",
            "List additional prerequisites. The server includes producers named in step_output bindings. " +
                "Use a step ID from this response or an existing step that survives this amendment. " +
                "An accepted dashboard review is loaded from the active subject; it does not require a dependency on its replaced step."
        );
        projected
            .withObject("/$defs/stepProposal/properties/goalIds")
            .put(
                "description",
                "List the goals this step covers. During AMEND, consult pendingGoalCoverage and supersessionImpact. " +
                    "If all covering steps are replaced, carry each still-pending goal ID onto a replacement, " +
                    "alongside any new goal IDs. A new goal does not replace a retained ID."
            );
        restrictStepInputs(projected);
        var goal = (ObjectNode) projected.at("/$defs/goalProposal");
        var goalId = goal.withObject("/properties/goalId");
        goalId.put(
            "description",
            "A fresh ID for a goal from the current request. Do not reuse any ID in existingGoalIds. " +
                "Reference retained goal IDs in steps[].goalIds without proposing them again."
        );
        var occupiedGoalIds = mapper.createArrayNode();
        request.at("/planSummary/goals").forEach(existing -> {
            if (existing.path("goalId").isTextual()) {
                occupiedGoalIds.add(existing.path("goalId"));
            }
        });
        if (!occupiedGoalIds.isEmpty()) {
            goalId.putObject("not").set("enum", occupiedGoalIds);
        }
        ((ObjectNode) goal.path("properties")).remove("sourceMessageId");
        var required = (ArrayNode) goal.path("required");
        for (int i = required.size() - 1; i >= 0; i--) {
            if (required.get(i).asText().equals("sourceMessageId")) {
                required.remove(i);
            }
        }
        var missing = (ObjectNode) projected.at("/$defs/question/properties/missingFields/items");
        missing.putArray("enum").add("intent").add("target");
        if (editableSubject()) {
            missing.put(
                "description",
                "The activeSubject already identifies the dashboard. Dispatch its requiredIntent " +
                    "for changes to that dashboard. Ask about a target only if the user refers to another unresolved resource."
            );
        } else if (selectedDeviceRef() != null) {
            missing.put(
                "description",
                "target is only for a different unresolved resource. " +
                    "The selected device is already resolved; dispatch the skill if it is the requested target."
            );
        }
        if (request.at("/planSummary/steps").isArray()) {
            var supersedes = (ObjectNode) projected.at(
                "/$defs/plannerResponse/properties/supersedesStepIds"
            );
            var allowed = supersedableStepIds();
            supersedes.put(
                "description",
                "Replace only offered supersedableStepIds. Executed history is immutable; add a new step after completed creation."
            );
            if (allowed.isEmpty()) {
                supersedes.put("maxItems", EMPTY_PARAMETER_COUNT);
            } else {
                ((ObjectNode) supersedes.path("items")).set("enum", allowed);
            }
            var decisions = (
                (ObjectNode) projected.at("/$defs/plannerResponse/properties/decision")
            ).putArray("enum");
            if (request.at("/planSummary/steps").isEmpty()) {
                decisions.add(PlannerDecision.PLAN.name());
            } else {
                decisions.add(PlannerDecision.AMEND.name()).add(PlannerDecision.CONTINUE.name());
            }
            decisions
                .add(PlannerDecision.ASK.name())
                .add(PlannerDecision.GREETING.name())
                .add(PlannerDecision.UNSUPPORTED.name());
            if (unresolvedDashboardTarget) {
                decisions.add(PlannerDecision.TARGET_UNRESOLVED.name());
            }
        }
        this.schema = projected;
    }

    public JsonNode schema() {
        return schema.deepCopy();
    }

    public JsonNode request() {
        var result = request.<ObjectNode>deepCopy();
        if (!bindingScope.inputs().isEmpty()) {
            result.set("inputBindingTypes", mapper.valueToTree(bindingScope.inputs()));
            result.set("factBindingTypes", mapper.valueToTree(bindingScope.facts()));
        }
        if (request.at("/planSummary/steps").isArray()) {
            result.set("supersedableStepIds", supersedableStepIds());
        }
        var existingPrerequisites = mapper.createArrayNode();
        for (var step : planSummary.steps()) {
            if (
                step.status() != StepStatus.SUPERSEDED &&
                step.status() != StepStatus.CANCELLED &&
                step.status() != StepStatus.FAILED &&
                step.stepId() != null
            ) {
                existingPrerequisites.add(step.stepId());
            }
        }
        if (!existingPrerequisites.isEmpty()) {
            result.set("existingPrerequisiteStepIds", existingPrerequisites);
        }
        String selectedDevice = selectedDeviceRef();
        if (selectedDevice != null) {
            result.put("selectedDeviceRef", selectedDevice);
        }
        var existingGoalIds = mapper.createArrayNode();
        var coverage = mapper.createArrayNode();
        for (var goal : planSummary.goals()) {
            if (goal.goalId() != null) {
                existingGoalIds.add(goal.goalId());
            }
            if (goal.disposition() != GoalDisposition.PENDING) {
                continue;
            }
            var entry = coverage.addObject().put("goalId", goal.goalId());
            var covering = entry.putArray("coveringStepIds");
            for (var step : planSummary.steps()) {
                if (
                    step.status() == StepStatus.SUPERSEDED || step.status() == StepStatus.CANCELLED
                ) {
                    continue;
                }
                if (step.goalIds() != null && step.goalIds().contains(goal.goalId())) {
                    covering.add(step.stepId());
                }
            }
        }
        if (!existingGoalIds.isEmpty()) {
            result.set("existingGoalIds", existingGoalIds);
        }
        if (!coverage.isEmpty()) {
            result.set("pendingGoalCoverage", coverage);
        }
        var dependencies = new LinkedHashMap<String, List<String>>();
        for (var step : planSummary.steps()) {
            dependencies.put(
                step.stepId(),
                step.dependsOn() == null ? List.of() : step.dependsOn()
            );
        }
        var impacts = mapper.createObjectNode();
        for (var id : dependencies.keySet()) {
            var affected = IntentPlanGraph.supersessionClosure(Set.of(id), dependencies);
            affected.remove(id);
            if (!affected.isEmpty()) {
                impacts.set(id, mapper.valueToTree(affected));
            }
        }
        if (!impacts.isEmpty()) {
            result.set("supersessionImpact", impacts);
        }
        long reviewChoices = resources
            .values()
            .stream()
            .filter(choice -> choice.path("kind").asText().equals("dashboard-review"))
            .count();
        int index = 0;
        for (var choice : result.path("resourceChoices")) {
            String ref = "resource" + ++index;
            ((ObjectNode) choice).put("ref", ref);
            if (choice.path("properties") instanceof ObjectNode properties) {
                properties.set("bindingFields", mapper.valueToTree(bindingFields(choice)));
                boolean focused =
                    request.at("/dialogue/focus/reviewId").isTextual() &&
                    request.at("/dialogue/focus/reviewId").equals(properties.path("reviewId"));
                boolean explicitBase =
                    !request.at("/dialogue/focus/reviewId").isTextual() &&
                    reviewChoices == SINGLE_ACTIVE_REVIEW &&
                    properties.path("explicitBase").asBoolean();
                boolean recentResult = origin(properties) == FocusOrigin.RECENT_RESULT;
                if (
                    choice.path("kind").asText().equals("dashboard-review") &&
                    (focused || explicitBase || recentResult)
                ) {
                    properties.put("role", "ACTIVE_SUBJECT");
                    result
                        .putObject("activeSubject")
                        .put("ref", ref)
                        .put("kind", "dashboard-review")
                        .set("label", choice.path("label").deepCopy());
                    var subject = result.withObject("/activeSubject");
                    if (properties.path("requiredIntent").isTextual()) {
                        subject.set("requiredIntent", properties.path("requiredIntent").deepCopy());
                    }
                    if (recentResult) {
                        subject.put("origin", FocusOrigin.RECENT_RESULT.name());
                    }
                    result
                        .withObject("/activeSubject")
                        .set(
                            "unavailableIntents",
                            properties.path("unavailableIntents").deepCopy()
                        );
                }
                properties.remove(List.of("deviceId", "sourceId"));
            }
        }
        if (result.has("activeSubject")) {
            for (var choice : result.path("resourceChoices")) {
                if (
                    choice.path("kind").asText().equals("device") &&
                    choice.path("properties") instanceof ObjectNode properties
                ) {
                    properties.put("role", "CONTEXT_RESOURCE");
                }
            }
        }
        var unavailable = new HashSet<String>();
        result
            .at("/activeSubject/unavailableIntents")
            .forEach(intent -> unavailable.add(intent.asText()));
        if (!unavailable.isEmpty()) {
            var catalogue = (ArrayNode) result.path("catalogue");
            for (int i = catalogue.size() - 1; i >= 0; i--) {
                if (unavailable.contains(catalogue.get(i).path("intentId").asText())) {
                    catalogue.remove(i);
                }
            }
            if (result.path("inputBindingTypes") instanceof ObjectNode types) {
                types.remove(unavailable);
            }
        }
        return result;
    }

    private ArrayNode supersedableStepIds() {
        var allowed = mapper.createArrayNode();
        var dependencies = new LinkedHashMap<String, List<String>>();
        for (var step : planSummary.steps()) {
            dependencies.put(
                step.stepId(),
                step.dependsOn() == null ? List.of() : step.dependsOn()
            );
        }
        for (var step : planSummary.steps()) {
            if (step.stepId() == null || step.status() == null || performed(step)) {
                continue;
            }
            var affected = IntentPlanGraph.supersessionClosure(Set.of(step.stepId()), dependencies);
            if (
                planSummary
                    .steps()
                    .stream()
                    .anyMatch(
                        dependent ->
                            affected.contains(dependent.stepId()) &&
                            dependent.status() != null &&
                            performed(dependent)
                    )
            ) {
                continue;
            }
            allowed.add(step.stepId());
        }
        return allowed;
    }

    /** Mirrors the canonical graph: a failed step with a successful receipt action is history. */
    private boolean performed(PlanSummaryStepsItem step) {
        if (step.status().hasImmutableExecution()) {
            return true;
        }
        if (step.receiptId() == null) {
            return false;
        }
        String receipt = step.receiptId() + ConfirmedInputs.RECEIPT_ACTION_SEPARATOR;
        for (var fact : request.path("facts")) {
            if (fact.path("receiptId").asText().startsWith(receipt)) {
                return true;
            }
        }
        return false;
    }

    private FocusOrigin origin(JsonNode properties) {
        String value = properties.path("subjectOrigin").asText(null);
        return value == null ? FocusOrigin.NONE : FocusOrigin.fromWire(value);
    }

    private boolean editableSubject() {
        return request().at("/activeSubject/requiredIntent").isTextual();
    }

    /** A recent result was not selected by the user, so another target may still be unresolved. */
    private boolean selectedEditableSubject() {
        return (
            editableSubject() &&
            !FocusOrigin.RECENT_RESULT.name().equals(request().at("/activeSubject/origin").asText())
        );
    }

    private String subjectWorkflow() {
        var required = request().at("/activeSubject/requiredIntent");
        return required.isTextual()
            ? "Its requiredIntent is " +
                  required.asText() +
                  ". Preserve the selected subject and choose its available lifecycle workflow; do not substitute creation or unexecuted-preview refinement."
            : "Its lifecycle allows no edit workflow now. Choose a workflow that the catalogue still offers, or explain that this review cannot be edited.";
    }

    private List<String> bindingFields(JsonNode choice) {
        return switch (choice.path("kind").asText()) {
            case "device" -> List.of("deviceId", "deviceIds");
            case "source" -> List.of("sourceId");
            case "dashboard" -> ExplicitDashboardLookup.editable(choice)
                ? List.of(ExplicitDashboardLookup.TARGET_FIELD)
                : List.of();
            default -> List.of();
        };
    }

    private void restrictInputReferences(ObjectNode projected) {
        var fields = new TreeSet<String>();
        for (var intent : request().path("catalogue")) {
            for (var field : intent.path("inputKeys")) {
                fields.add(field.asText());
            }
        }
        if (fields.isEmpty()) {
            return;
        }
        JsonNode original = projected.at("/$defs/input").deepCopy();
        var inputs = mapper.createObjectNode().putArray("oneOf");
        for (String field : fields) {
            var input = original.<ObjectNode>deepCopy();
            input.withObject("/properties").putObject("field").put("const", field);
            var variants = projected.at("/$defs/binding/oneOf").<ArrayNode>deepCopy();
            for (int i = variants.size() - 1; i >= 0; i--) {
                if (
                    !projectedKind(
                        variants.get(i).at("/properties/kind/const"),
                        PlannerBindingKind.RESOURCE_REFS
                    )
                ) {
                    continue;
                }
                var refs = (ObjectNode) variants.get(i).at("/properties/refs");
                var values = refs.withObject("/items").putArray("enum");
                resources.forEach((ref, choice) -> {
                    if (value(choice, field) != null) {
                        values.add(ref);
                    }
                });
                if (values.isEmpty()) {
                    variants.remove(i);
                } else if (!field.equals("deviceIds")) {
                    refs.put("maxItems", MAX_SCALAR_REFERENCES);
                }
            }
            input.withObject("/properties").putObject("binding").set("oneOf", variants);
            inputs.add(input);
        }
        ((ObjectNode) projected.path("$defs")).set(
            "input",
            mapper.createObjectNode().set("oneOf", inputs)
        );
    }

    private void restrictStepInputs(ObjectNode projected) {
        var groups = new LinkedHashMap<Map<String, String>, List<String>>();
        for (var intent : request().path("catalogue")) {
            var fields = new TreeSet<String>();
            intent.path("inputKeys").forEach(field -> fields.add(field.asText()));
            var types = new LinkedHashMap<String, String>();
            fields.forEach(field ->
                types.put(
                    field,
                    Objects.requireNonNullElse(
                        bindingScope.inputType(intent.path("intentId").asText(), field),
                        ""
                    )
                )
            );
            groups
                .computeIfAbsent(Map.copyOf(types), ignored -> new ArrayList<>())
                .add(intent.path("intentId").asText());
        }
        if (groups.isEmpty()) {
            return;
        }
        var definitions = (ObjectNode) projected.path("$defs");
        var original = (ObjectNode) definitions.path(CANONICAL_STEP_DEFINITION);
        var alternatives = mapper.createArrayNode();
        groups.forEach((fields, intents) -> {
            var step = original.deepCopy();
            var properties = (ObjectNode) step.path("properties");
            var ids = properties.withObject("/intentId").putArray("enum");
            intents.forEach(ids::add);
            var inputs = properties.withObject("/inputs");
            if (fields.isEmpty()) {
                inputs.put("maxItems", EMPTY_PARAMETER_COUNT);
            } else {
                var allowed = inputs.putObject("items").putArray("oneOf");
                for (var input : definitions.at("/input/oneOf")) {
                    String field = input.at("/properties/field/const").asText();
                    if (fields.containsKey(field)) {
                        allowed.add(
                            bindingScope.projectInput(
                                mapper,
                                input,
                                fields.get(field),
                                request.path("facts")
                            )
                        );
                    }
                }
            }
            alternatives.add(step);
        });
        var steps = (ObjectNode) definitions.at("/plannerResponse/properties/steps");
        // Every decision variant repeats plannerResponse. A shared definition keeps the steps to one copy.
        definitions.putObject(PROPOSED_STEP_DEFINITION).set("oneOf", alternatives);
        steps.putObject("items").put("$ref", DEFINITIONS_POINTER + PROPOSED_STEP_DEFINITION);
        definitions.remove(CANONICAL_STEP_DEFINITION);
    }

    public JsonNode normalize(JsonNode wire, ProtocolValidator validator) {
        if (
            PlannerDecision.recognized(wire.path("decision").asText())
                .filter(PlannerDecision.TARGET_UNRESOLVED::equals)
                .isPresent() &&
            !unresolvedDashboardTarget
        ) {
            throw new ModelProposalRejected(
                wire,
                "TARGET_UNRESOLVED requires an owner lookup outcome in the current resource choices."
            );
        }
        bindingScope.validate(wire);
        var unavailable = request().at("/activeSubject/unavailableIntents");
        for (var step : wire.path("steps")) {
            for (var intent : unavailable) {
                if (intent.equals(step.path("intentId"))) {
                    throw new ModelProposalRejected(
                        wire,
                        "PLANNER_INTENT_UNAVAILABLE_FOR_SUBJECT: " +
                            intent.asText() +
                            " is unavailable for the selected review. " +
                            subjectWorkflow()
                    );
                }
            }
        }
        for (var step : wire.path("steps")) {
            checkReferences(step.path("inputs"), wire);
        }
        requireRequestedDashboard(wire);
        for (var choice : wire.at("/question/choices")) {
            checkReferences(choice.path("bindings"), wire);
        }
        for (var step : wire.path("steps")) {
            var intent = step.path("intentId");
            var entry = StreamSupport.stream(request.path("catalogue").spliterator(), false)
                .filter(item -> intent.equals(item.path("intentId")))
                .findFirst()
                .orElse(null);
            if (entry == null) {
                continue;
            }
            for (var input : step.path("inputs")) {
                var field = input.path("field");
                boolean allowed = StreamSupport.stream(
                    entry.path("inputKeys").spliterator(),
                    false
                ).anyMatch(field::equals);
                if (!allowed) {
                    throw new ModelProposalRejected(
                        wire,
                        "PLANNER_PARAMETER_NOT_ALLOWED: " +
                            "use only the selected intent's catalogue inputKeys " +
                            entry.path("inputKeys") +
                            ". Omit unrelated bindings."
                    );
                }
            }
        }
        var usedGoalIds = new HashSet<String>();
        request
            .at("/planSummary/goals")
            .forEach(goal -> usedGoalIds.add(goal.path("goalId").asText()));
        for (var goal : wire.path("proposedGoals")) {
            if (goal.path("goalId").isTextual() && !usedGoalIds.add(goal.path("goalId").asText())) {
                throw new ModelProposalRejected(
                    wire,
                    "PLANNER_GOAL_ID_ALREADY_USED: assign a fresh goalId to each new goal. " +
                        "Use existing goal IDs only in steps[].goalIds or supersedesGoalIds."
                );
            }
        }
        try {
            validator.validateRegistered(schema, wire);
        } catch (ProtocolValidator.RegisteredViolation invalid) {
            throw new ModelProposalRejected(
                wire,
                VERSION +
                    ": " +
                    invalid.locations() +
                    ". Use resource_refs from the supplied choices, no literal UUIDs or sourceMessageId; planner questions are intent/target only."
            );
        }
        PlannerDecision decision = PlannerDecision.fromWire(wire.path("decision").textValue());
        if (
            decision == PlannerDecision.ASK &&
            selectedEditableSubject() &&
            wire.at("/question/choices").isEmpty()
        ) {
            for (var field : wire.at("/question/missingFields")) {
                if (field.asText().equals("target")) {
                    throw new ModelProposalRejected(
                        wire,
                        "SELECTED_SUBJECT_REQUIRES_SKILL_DISPATCH: activeSubject already resolves the work item. " +
                            "Dispatch its requiredIntent for domain changes/questions; target ambiguity needs actual scoped choices, not a repeated domain-value question."
                    );
                }
            }
        }
        if (decision == PlannerDecision.ASK && selectedDeviceIsOnlyTarget(wire)) {
            throw new ModelProposalRejected(
                wire,
                "SELECTED_DEVICE_REQUIRES_SKILL_DISPATCH: the only target offered is the already selected device. " +
                    "Dispatch the requested workflow with that binding and let the step ask about its parameters."
            );
        }
        var result = wire.deepCopy();
        for (var goal : result.path("proposedGoals")) {
            ((ObjectNode) goal).put("sourceMessageId", request.path("messageId").asText());
        }
        for (var step : result.path("steps")) {
            var dependencies = ((ObjectNode) step).withArray("dependsOn");
            var declared = new HashSet<String>();
            dependencies.forEach(dependency -> declared.add(dependency.asText()));
            for (var input : step.path("inputs")) {
                var binding = input.path("binding");
                if (projectedKind(binding.path("kind"), PlannerBindingKind.STEP_OUTPUT)) {
                    String producer = binding.path("stepId").asText();
                    if (declared.add(producer)) {
                        dependencies.add(producer);
                    }
                }
            }
            lowerInputs(step.path("inputs"), wire);
        }
        for (var choice : result.at("/question/choices")) {
            lowerInputs(choice.path("bindings"), wire);
        }
        return result;
    }

    /** Without the binding an edit would silently fall back to another dashboard of the dialogue. */
    private void requireRequestedDashboard(JsonNode wire) {
        String requested = resources
            .entrySet()
            .stream()
            .filter(entry -> ExplicitDashboardLookup.editable(entry.getValue()))
            .map(Map.Entry::getKey)
            .findFirst()
            .orElse(null);
        if (requested == null) {
            return;
        }
        for (var step : wire.path("steps")) {
            if (!DASHBOARD_EDITS.contains(step.path("intentId").asText())) {
                continue;
            }
            boolean bound = StreamSupport.stream(step.path("inputs").spliterator(), false).anyMatch(
                input ->
                    ExplicitDashboardLookup.TARGET_FIELD.equals(input.path("field").asText()) &&
                    requested.equals(input.at("/binding/refs/0").asText())
            );
            if (!bound) {
                throw new ModelProposalRejected(
                    wire,
                    "REQUESTED_DASHBOARD_NOT_BOUND: the message names " +
                        requested +
                        ". Use its requiredIntent and bind " +
                        ExplicitDashboardLookup.TARGET_FIELD +
                        " to it with resource_refs."
                );
            }
        }
    }

    private boolean selectedDeviceIsOnlyTarget(JsonNode wire) {
        var question = wire.path("question");
        if (
            question.path("missingFields").size() != SINGLE_TARGET_FIELD ||
            !"target".equals(question.at("/missingFields/0").asText())
        ) {
            return false;
        }
        var choices = question.path("choices");
        String device = selectedDeviceRef();
        if (device == null) {
            return false;
        }
        if (choices.isEmpty()) {
            return true;
        }
        if (
            choices.size() != SINGLE_TARGET_CHOICE ||
            choices.at("/0/bindings").size() != SINGLE_TARGET_BINDING
        ) {
            return false;
        }
        var binding = choices.at("/0/bindings/0");
        if (
            !binding.path("field").asText().equals("deviceId") &&
            !binding.path("field").asText().equals("deviceIds")
        ) {
            return false;
        }
        var ref = binding.at("/binding/refs/0").asText();
        return (
            projectedKind(binding.at("/binding/kind"), PlannerBindingKind.RESOURCE_REFS) &&
            binding.at("/binding/refs").size() == MAX_SCALAR_REFERENCES &&
            device.equals(ref)
        );
    }

    private String selectedDeviceRef() {
        var devices = resources
            .entrySet()
            .stream()
            .filter(entry -> "device".equals(entry.getValue().path("kind").asText()))
            .toList();
        return devices.size() == SINGLE_SELECTED_DEVICE &&
            "UI_CONTEXT".equals(devices.getFirst().getValue().at("/properties/selection").asText())
            ? devices.getFirst().getKey()
            : null;
    }

    private void checkReferences(JsonNode inputs, JsonNode wire) {
        for (var input : inputs) {
            if (projectedKind(input.at("/binding/kind"), PlannerBindingKind.RESOURCE_REFS)) {
                for (var ref : input.at("/binding/refs")) {
                    if (
                        resources.containsKey(ref.asText()) &&
                        value(resources.get(ref.asText()), input.path("field").asText()) == null
                    ) {
                        reject(wire, "RESOURCE_REFERENCE_FIELD_MISMATCH");
                    }
                }
            }
        }
    }

    /** A canonical proposal rejected by graph validation must be shown in the same wire language on correction. */
    public JsonNode correction(JsonNode rejected) {
        var result = rejected.deepCopy();
        for (var goal : result.path("proposedGoals")) {
            if (goal instanceof ObjectNode object) {
                object.remove("sourceMessageId");
            }
        }
        for (var step : result.path("steps")) {
            raiseInputs(step.path("inputs"));
        }
        for (var choice : result.at("/question/choices")) {
            raiseInputs(choice.path("bindings"));
        }
        return result;
    }

    private void lowerInputs(JsonNode inputs, JsonNode wire) {
        for (var input : inputs) {
            if (!projectedKind(input.at("/binding/kind"), PlannerBindingKind.RESOURCE_REFS)) {
                continue;
            }
            String field = input.path("field").asText();
            var refs = input.at("/binding/refs");
            if (!field.equals("deviceIds") && refs.size() != MAX_SCALAR_REFERENCES) {
                reject(wire, "RESOURCE_FIELD_REQUIRES_ONE_REFERENCE");
            }
            var values = mapper.createArrayNode();
            for (var ref : refs) {
                JsonNode value = value(resources.get(ref.asText()), field);
                if (value == null) {
                    reject(wire, "RESOURCE_REFERENCE_FIELD_MISMATCH");
                }
                values.add(value);
            }
            var binding = mapper.createObjectNode().put("kind", BindingKind.LITERAL.wireValue());
            binding.set("value", field.equals("deviceIds") ? values : values.get(0));
            ((ObjectNode) input).set("binding", binding);
        }
    }

    private void raiseInputs(JsonNode inputs) {
        for (var input : inputs) {
            if (!projectedKind(input.at("/binding/kind"), PlannerBindingKind.LITERAL)) {
                continue;
            }
            String field = input.path("field").asText();
            var values = mapper.createArrayNode();
            if (input.at("/binding/value").isArray()) {
                input.at("/binding/value").forEach(values::add);
            } else {
                values.add(input.at("/binding/value"));
            }
            var binding = mapper
                .createObjectNode()
                .put("kind", PlannerBindingKind.RESOURCE_REFS.wireValue());
            var refs = binding.putArray("refs");
            for (var item : values) {
                resources.forEach((ref, resource) -> {
                    if (item.equals(value(resource, field))) {
                        refs.add(ref);
                    }
                });
            }
            ((ObjectNode) input).set("binding", binding);
        }
    }

    private JsonNode value(JsonNode choice, String field) {
        if (choice == null) {
            return null;
        }
        String kind = choice.path("kind").asText();
        if (kind.equals("device") && List.of("deviceId", "deviceIds").contains(field)) {
            return choice.path("properties").get("deviceId");
        }
        if (kind.equals("source") && field.equals("sourceId")) {
            return choice.path("properties").get("sourceId");
        }
        if (
            field.equals(ExplicitDashboardLookup.TARGET_FIELD) &&
            ExplicitDashboardLookup.editable(choice)
        ) {
            return choice.path("properties").get(field);
        }
        return null;
    }

    private boolean projectedKind(JsonNode value, PlannerBindingKind expected) {
        return (
            value.isTextual() &&
            PlannerBindingKind.inspect(value.textValue()).orElse(null) == expected
        );
    }

    private void reject(JsonNode proposal, String code) {
        throw new ModelProposalRejected(
            proposal,
            VERSION +
                ": " +
                code +
                ". Bind deviceId/deviceIds only to device choices, sourceId only to source choices and dashboardId only to a dashboard choice that offers it. Leave unknown resources unbound for the selected skill."
        );
    }
}
