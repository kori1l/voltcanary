package com.voltcanary.aiagent.nativeops;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.voltcanary.aiagent.adapter.PrimaryOrchestrationJournal;
import com.voltcanary.aiagent.i18n.AssistantMessages;
import com.voltcanary.aiagent.llm.AiResolvedModel;
import com.voltcanary.aiagent.model.AgentAction;
import com.voltcanary.aiagent.model.AgentPlan;
import com.voltcanary.aiagent.model.AgentTool;
import com.voltcanary.aiagent.orchestration.context.ContextSources;
import com.voltcanary.aiagent.orchestration.contract.AssistantProtocol;
import com.voltcanary.aiagent.orchestration.contract.PlanningResourceKind;
import com.voltcanary.aiagent.orchestration.contract.ProtocolValidator;
import com.voltcanary.aiagent.orchestration.contract.SkillRegistry;
import com.voltcanary.aiagent.orchestration.contract.StepOutcome;
import com.voltcanary.aiagent.orchestration.contract.StepStatus;
import com.voltcanary.aiagent.orchestration.plan.IntentPlans;
import com.voltcanary.aiagent.orchestration.plan.OrchestrationPorts;
import com.voltcanary.aiagent.port.PlanStore;
import com.voltcanary.aiagent.port.TraceStatus;
import com.voltcanary.aiagent.service.AuthorizedPlanningContext;
import com.voltcanary.aiagent.service.PlanningInputGuard;
import com.voltcanary.aiagent.settings.PrimaryAssistantProperties;
import com.voltcanary.aiagent.trace.AssistantTrace;
import com.voltcanary.common.business.nativeops.NativeReviewStatus;
import com.voltcanary.vcl.VclBooleanTokens;
import com.voltcanary.vcl.VclCanonical;
import com.voltcanary.vcl.VclDocument;
import com.voltcanary.vcl.VclSourceBindingDescription;
import java.time.Clock;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/** Focused native creation preparation. HTTP completes before the existing short review-store transaction. */
@Component
@RequiredArgsConstructor
public class NativeTableWorkflow {

    private static final int SINGLE_CAPTURE_SELECTION = 1;
    private static final int CAPTURE_REFERENCE_COMPONENTS = 2;
    private static final int PRESERVE_EMPTY_CAPTURE_COMPONENTS = -1;
    private static final long MIN_PREPARED_REVISION = 1L;

    private final ObjectMapper mapper;
    private final ProtocolValidator validator;
    private final NativeOwnerClient owner;
    private final PrimaryAssistantProperties properties;
    private final AuthorizedPlanningContext authority;
    private final PlanStore reviews;
    private final PrimaryOrchestrationJournal journal;
    private final Clock clock;

    private VclSourceBindingDescription mappingSource(
        IntentPlans.ModelInput input,
        OrchestrationPorts.Session session,
        String submitted
    ) {
        require(properties.isNativeDataEnabled(), "NATIVE_AUTHORING_DISABLED");
        require(input.token().owner().equals(session.owner()), "NATIVE_SESSION_SCOPE_CHANGED");
        checkSession(session);
        var refs = new ArrayList<String>();
        for (var item : validator.parse(submitted).path("selection")) {
            if ("sourceBinding".equals(item.path("field").asText())) {
                refs.add(item.path("ref").asText());
            }
        }
        require(
            refs.size() == SINGLE_CAPTURE_SELECTION,
            "SOURCE_CAPTURE_EXPLICIT_SELECTION_REQUIRED"
        );
        var parts = refs.getFirst().split(":", PRESERVE_EMPTY_CAPTURE_COMPONENTS);
        require(parts.length == CAPTURE_REFERENCE_COMPONENTS, "SOURCE_CAPTURE_SELECTION_INVALID");
        return owner
            .sourceCapture(
                session.authorization(),
                session.owner(),
                UUID.fromString(parts[0]),
                Long.parseLong(parts[1])
            )
            .source();
    }

    ContextSources.Page mappingContext(
        IntentPlans.ModelInput input,
        OrchestrationPorts.Session session,
        String submitted
    ) {
        var source = mappingSource(input, session, submitted);
        var data = mapper.createObjectNode();
        var context = data
            .putObject("context")
            .put("bindingId", source.id().toString())
            .put("schemaRevision", source.schemaRevision());
        context.set("fields", source.definition().path("fields"));
        data.set("operationSchema", NativeMappingSkill.commandSchema(validator));
        return new ContextSources.Page(
            SkillRegistry.digest(data.toString()),
            clock.instant(),
            data,
            null
        );
    }

    OrchestrationPorts.Prepared prepareMapping(
        IntentPlans.ModelInput input,
        AssistantProtocol.Command command,
        OrchestrationPorts.Session session,
        String submitted
    ) {
        require(
            NativeMappingSkill.COMMAND.equals(command.schemaId()) &&
                "1".equals(command.schemaVersion()),
            "NATIVE_SKILL_VERSION_CHANGED"
        );
        var source = mappingSource(input, session, submitted);
        var payload = command.payload();
        validator.validateRegistered(NativeMappingSkill.commandSchema(validator), payload);
        var field = UUID.fromString(payload.path("fieldId").textValue());
        var conversion = payload.path("conversion");
        VclBooleanTokens.parse(conversion, "/conversion");
        var preview = owner.previewMapping(
            session.authorization(),
            session.owner(),
            source.id(),
            source.schemaRevision(),
            field,
            conversion,
            payload.path("sample")
        );
        require(
            source.snapshotId().toString().equals(preview.path("schemaSnapshotId").asText()),
            "NATIVE_MAPPING_PREVIEW_CHANGED"
        );
        var action = new AgentAction(
            UUID.randomUUID(),
            AgentTool.APPLY_SOURCE_MAPPING,
            AssistantMessages.APPLY_SOURCE_MAPPING.text(),
            AssistantMessages.REVIEW_THE_BOOLEAN_CONVERSION_RULES.text(),
            true,
            Map.of(
                "accountId",
                session.owner().accountId().toString(),
                "userId",
                session.owner().userId().toString(),
                "bindingId",
                source.id().toString(),
                "schemaRevision",
                source.schemaRevision(),
                "fieldId",
                field.toString(),
                "conversion",
                conversion,
                "mappingDigest",
                preview.path("mappingDigest").textValue(),
                "mappingExample",
                Map.of("sample", payload.path("sample"), "literal", preview.path("literal"))
            )
        );
        var plan = new AgentPlan(
            UUID.randomUUID(),
            session.owner().userId(),
            input.currentMessage().text(),
            AssistantMessages.SOURCE_MAPPING_PREPARED.text(),
            AssistantMessages.REVIEW_THE_CONVERSION_BEFORE_CONFIRMING.text(),
            List.of(AssistantProtocol.VERSION),
            List.of(action),
            clock.instant()
        );
        var saved = reviews.save(
            plan,
            new AuthorizedPlanningContext.Prepared(session.owner(), Map.of(), List.of())
        );
        journal.bind(saved.plan().id(), input.state().planId(), step(input));
        return new OrchestrationPorts.Prepared(
            new IntentPlans.Review(
                saved.plan().id(),
                saved.version(),
                saved.digest(),
                List.of(action.id()),
                true
            ),
            List.of()
        );
    }

    public Set<String> capabilities(OrchestrationPorts.Session session) {
        if (!properties.isNativeDataEnabled()) {
            return Set.of();
        }
        try {
            checkSession(session);
            owner.language(session.authorization());
            return Set.of(NativeTableSkill.CAPABILITY);
        } catch (RuntimeException unavailable) {
            // The assistant continues without native tables; other skills do not need this owner.
            AssistantTrace.event(
                "NATIVE_CAPABILITIES",
                TraceStatus.FAILED,
                unavailable.getClass().getSimpleName(),
                Map.of()
            );
            return Set.of();
        }
    }

    public ContextSources.Page context(OrchestrationPorts.Session session) {
        require(properties.isNativeDataEnabled(), "NATIVE_AUTHORING_DISABLED");
        checkSession(session);
        var language = owner.language(session.authorization());
        var data = mapper.createObjectNode();
        var context = data.putObject("context");
        context
            .put("authoringProfile", NativeCollectionDraft.PROFILE)
            .put("registryDigest", language.at("/registry/registryDigest").asText())
            .put("ruleExecutionReady", false)
            .put("historicalQueriesReady", false);
        data.set("operationSchema", NativeCollectionDraft.schema(mapper));
        return new ContextSources.Page(
            SkillRegistry.digest(data.toString()),
            clock.instant(),
            data,
            null
        );
    }

    public void validate(JsonNode response) {
        if (response.path("outcome").asText().equals(StepOutcome.PREPARED.name())) {
            new NativeCollectionDraft(response.at("/command/payload"), validator, mapper);
        }
    }

    public OrchestrationPorts.Prepared prepare(
        IntentPlans.ModelInput input,
        AssistantProtocol.Manifest skill,
        AssistantProtocol.Command command,
        OrchestrationPorts.Session session,
        AiResolvedModel selected
    ) {
        require(
            properties.isNativeDataEnabled() && skill.intentId().equals(NativeTableSkill.INTENT),
            "NATIVE_AUTHORING_DISABLED"
        );
        require(
            skill.skillId().equals("native-table") &&
                skill.skillVersion().equals(NativeTableSkill.VERSION) &&
                command.schemaId().equals(NativeTableSkill.INTENT + ":command:1") &&
                command.schemaVersion().equals(NativeTableSkill.VERSION),
            "NATIVE_SKILL_VERSION_CHANGED"
        );
        checkSession(session);
        owner.language(session.authorization());
        var draft = new NativeCollectionDraft(command.payload(), validator, mapper);
        new PlanningInputGuard().inspect(mapper.convertValue(draft.value(), Map.class));
        String step = step(input);
        String key = idempotencyKey(input, session, step, draft);
        var reserved = owner.reserve(session.authorization(), key, draft.fieldKeys());
        require(
            Set.of(NativeReviewStatus.RESERVED, NativeReviewStatus.PREPARED).contains(
                reserved.status()
            ),
            "NATIVE_RESERVATION_NOT_PREPARABLE"
        );
        var document = draft.document(reserved.datasetId(), reserved.fieldIds(), mapper);
        var prepared = owner.prepare(session.authorization(), reserved.id(), document.json());
        requireUnchanged(prepared, reserved, document);
        var action = creation(prepared, key, document, draft);
        var plan = new AgentPlan(
            UUID.randomUUID(),
            session.owner().userId(),
            input.currentMessage().text(),
            AssistantMessages.NEW_TABLE_PREPARED.text(),
            AssistantMessages.REVIEW_THE_FIELDS_AND_CONFIRM_CREATION.text(),
            List.of(AssistantProtocol.VERSION, NativeCollectionDraft.PROFILE),
            List.of(action),
            clock.instant()
        );
        if (selected != null) {
            plan = withModel(plan, selected);
        }
        var ref = reference(prepared);
        authority.revalidate(List.of(ref), session.authorization());
        var saved = reviews.saveBounded(
            plan,
            new AuthorizedPlanningContext.Prepared(
                session.owner(),
                Map.of("nativeProfile", NativeCollectionDraft.PROFILE),
                List.of(ref)
            ),
            prepared.expiresAt()
        );
        journal.bind(saved.plan().id(), input.state().planId(), step);
        var review = new IntentPlans.Review(
            saved.plan().id(),
            saved.version(),
            saved.digest(),
            List.of(action.id()),
            true
        );
        return new OrchestrationPorts.Prepared(
            review,
            List.of(
                new IntentPlans.Output(
                    "datasetId",
                    "dataset-id",
                    review.reviewId(),
                    action.id(),
                    "/datasetId",
                    PlanningResourceKind.DATASET
                )
            )
        );
    }

    private static String idempotencyKey(
        IntentPlans.ModelInput input,
        OrchestrationPorts.Session session,
        String step,
        NativeCollectionDraft draft
    ) {
        return (
            "ai-native-" +
            VclCanonical.sha256(
                session.owner() +
                    "\n" +
                    input.state().planId() +
                    "\n" +
                    step +
                    "\n" +
                    input.token().requestId() +
                    "\n" +
                    VclCanonical.encode(draft.value())
            )
        );
    }

    /** The owner must have prepared exactly the reserved table with the document sent to it. */
    private void requireUnchanged(
        NativeOwnerClient.Review prepared,
        NativeOwnerClient.Review reserved,
        VclDocument document
    ) {
        require(
            prepared.id().equals(reserved.id()) &&
                prepared.datasetId().equals(reserved.datasetId()) &&
                prepared.receiptId().equals(reserved.receiptId()) &&
                prepared.fieldIds().equals(reserved.fieldIds()) &&
                prepared.expiresAt().equals(reserved.expiresAt()) &&
                prepared.revision() >= MIN_PREPARED_REVISION &&
                prepared.digest() != null &&
                prepared.status() == NativeReviewStatus.PREPARED &&
                VclCanonical.semanticDigest(document).equals(prepared.semanticDigest()) &&
                document.spec().equals(prepared.diff()),
            "NATIVE_PREPARATION_CHANGED"
        );
    }

    private AgentAction creation(
        NativeOwnerClient.Review prepared,
        String key,
        VclDocument document,
        NativeCollectionDraft draft
    ) {
        var values = Map.<String, Object>of(
            "protocol",
            NativeTableSkill.PROTOCOL,
            "ownerReviewId",
            prepared.id().toString(),
            "ownerReviewRevision",
            prepared.revision(),
            "ownerReviewDigest",
            prepared.digest(),
            "ownerReceiptId",
            prepared.receiptId().toString(),
            "datasetId",
            prepared.datasetId().toString(),
            "ownerIdempotencyKey",
            key,
            "semanticDigest",
            prepared.semanticDigest(),
            "document",
            mapper.convertValue(document.json(), Map.class)
        );
        return new AgentAction(
            UUID.randomUUID(),
            AgentTool.CREATE_NATIVE_TABLE,
            AssistantMessages.CREATE_TABLE.text() + draft.value().path("label").asText() + "»",
            AssistantMessages.TABLE_WITH.text() +
                draft.fieldKeys().size() +
                AssistantMessages.FIELDS.text(),
            true,
            values
        );
    }

    private static AuthorizedPlanningContext.ResourceRef reference(
        NativeOwnerClient.Review prepared
    ) {
        return new AuthorizedPlanningContext.ResourceRef(
            "native-review",
            PlanningResourceKind.NATIVE_REVIEW,
            prepared.id().toString(),
            Map.of(
                "reviewDigest",
                prepared.digest(),
                "revision",
                prepared.revision(),
                "datasetId",
                prepared.datasetId().toString(),
                "receiptId",
                prepared.receiptId().toString()
            )
        );
    }

    private static AgentPlan withModel(AgentPlan plan, AiResolvedModel selected) {
        return new AgentPlan(
            plan.id(),
            plan.userId(),
            plan.userMessage(),
            plan.summary(),
            plan.explanation(),
            plan.safetyNotes(),
            plan.actions(),
            plan.createdAt(),
            selected.provider().getProviderType().name(),
            selected.provider().getName(),
            selected.modelConfig().getModelId(),
            selected.provider().getId(),
            selected.modelConfig().getId(),
            false
        );
    }

    private void checkSession(OrchestrationPorts.Session session) {
        require(
            authority.scope(session.user(), session.authorization()).equals(session.owner()),
            "NATIVE_SESSION_SCOPE_CHANGED"
        );
    }

    public static String step(IntentPlans.ModelInput input) {
        return input
            .state()
            .steps()
            .stream()
            .filter(value -> value.status() == StepStatus.PREPARING)
            .findFirst()
            .orElseThrow()
            .stepId();
    }

    private static void require(boolean value, String code) {
        if (!value) {
            throw IntentPlans.reject(code);
        }
    }
}
