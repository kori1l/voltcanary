package com.voltcanary.aiagent.devicegroup;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.voltcanary.aiagent.i18n.AssistantMessages;
import com.voltcanary.aiagent.llm.AiResolvedModel;
import com.voltcanary.aiagent.model.AgentAction;
import com.voltcanary.aiagent.model.AgentPlan;
import com.voltcanary.aiagent.model.AgentTool;
import com.voltcanary.aiagent.nativeops.NativeTableWorkflow;
import com.voltcanary.aiagent.orchestration.context.ContextSources;
import com.voltcanary.aiagent.orchestration.context.HistoryPagePolicy;
import com.voltcanary.aiagent.orchestration.contract.AssistantProtocol;
import com.voltcanary.aiagent.orchestration.contract.DialogueMessageRole;
import com.voltcanary.aiagent.orchestration.contract.PlanningResourceKind;
import com.voltcanary.aiagent.orchestration.contract.ProtocolValidator;
import com.voltcanary.aiagent.orchestration.contract.SkillRegistry;
import com.voltcanary.aiagent.orchestration.plan.DeviceReviewBlocked;
import com.voltcanary.aiagent.orchestration.plan.IntentPlanStore;
import com.voltcanary.aiagent.orchestration.plan.IntentPlans;
import com.voltcanary.aiagent.orchestration.plan.OrchestrationPorts;
import com.voltcanary.aiagent.orchestration.plan.StepPreparationFailure;
import com.voltcanary.aiagent.port.PlanStore;
import com.voltcanary.aiagent.port.PrimaryReviewBindings;
import com.voltcanary.aiagent.service.AuthorizedPlanningContext;
import java.time.Clock;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import lombok.RequiredArgsConstructor;

/** Turns a pasted list and its corrections into one immutable review of the ready rows. */
@RequiredArgsConstructor
public final class DeviceGroupWorkflow {

    static final String DRAFT_FIELD = "deviceGroup";
    private static final String CORRECTION_CATEGORY = "VALIDATION";
    private static final String CORRECTION_REJECTED = "DEVICE_LIST_CORRECTION_REJECTED";

    private final ObjectMapper mapper;
    private final ProtocolValidator validator;
    private final IntentPlanStore plans;
    private final PlanStore reviews;
    private final AuthorizedPlanningContext authority;
    private final ContextSources.History history;
    private final PrimaryReviewBindings journal;
    private final Clock clock;

    ContextSources.Page context(IntentPlans.ModelInput input, OrchestrationPorts.Session session) {
        var catalogue = catalogue(input, session);
        var data = mapper.createObjectNode();
        var context = data.putObject("context");
        var types = context.putArray("deviceTypes");
        types(catalogue).stream().sorted().forEach(types::add);
        var rows = context.putArray("currentRows");
        draft(input, session).ifPresent(draft ->
            checks(session, catalogue)
                .check(draft)
                .forEach(checked -> {
                    var row = rows.addObject().put("row", checked.row().number());
                    row.set("values", mapper.valueToTree(checked.row().values()));
                    row.put("omitted", checked.row().omitted());
                    row.set("issues", mapper.valueToTree(checked.issues()));
                })
        );
        data.set("operationSchema", DeviceGroupSkill.schema(mapper));
        return new ContextSources.Page(
            SkillRegistry.digest(data.toString()),
            clock.instant(),
            data,
            null
        );
    }

    /** The current unexecuted list, stored with the review the user is looking at. */
    Optional<DeviceGroupDraft> draft(
        IntentPlans.ModelInput input,
        OrchestrationPorts.Session session
    ) {
        return review(input, session)
            .filter(stored -> !stored.status().executionStarted())
            .flatMap(stored -> saved(stored.plan().id(), session));
    }

    Optional<PlanStore.Stored> review(
        IntentPlans.ModelInput input,
        OrchestrationPorts.Session session
    ) {
        var request = validator.parse(
            plans.request(session.owner(), input.state().planId(), input.token().requestId())
        );
        String id = request.path("selectedReviewId").asText(input.state().focus().reviewId());
        if (id == null) {
            return Optional.empty();
        }
        var stored = reviews.find(UUID.fromString(id), session.owner());
        return saved(stored.plan().id(), session).map(draft -> stored);
    }

    OrchestrationPorts.Prepared prepare(
        IntentPlans.ModelInput input,
        AssistantProtocol.Command command,
        OrchestrationPorts.Session session,
        AiResolvedModel selected
    ) {
        if (
            !command.schemaId().equals(DeviceGroupSkill.COMMAND_SCHEMA) ||
            !command.schemaVersion().equals(DeviceGroupSkill.VERSION)
        ) {
            throw IntentPlans.reject("DEVICE_GROUP_SKILL_VERSION_CHANGED");
        }
        validator.validateRegistered(DeviceGroupSkill.schema(mapper), command.payload());
        var catalogue = catalogue(input, session);
        var check = checks(session, catalogue);
        var messages = userMessages(input, session);
        var draft = requested(input, session, command.payload(), messages);
        draft = draft.types(
            typeNames(command.payload(), types(catalogue)),
            text(command.payload().path(DeviceGroupSkill.DEFAULT_TYPE))
        );
        draft = corrected(draft, command.payload(), messages, check);
        var rows = check.check(draft);
        if (rows.stream().noneMatch(DeviceGroupCheck.Checked::ready)) {
            throw new DeviceReviewBlocked(
                DeviceReviewBlocked.Reason.DEVICE_LIST_NEEDS_CORRECTIONS,
                List.of(),
                DeviceGroupReviewText.corrections(rows)
            );
        }
        var plan = plan(input, session, rows, selected);
        authority.revalidate(catalogue.refs(), session.authorization());
        var saved = reviews.save(
            plan,
            new AuthorizedPlanningContext.Prepared(
                session.owner(),
                Map.of(DRAFT_FIELD, mapper.convertValue(draft, Map.class)),
                catalogue.refs()
            )
        );
        journal.bind(saved.plan().id(), input.state().planId(), NativeTableWorkflow.step(input));
        return new OrchestrationPorts.Prepared(
            new IntentPlans.Review(
                saved.plan().id(),
                saved.version(),
                saved.digest(),
                saved.plan().actions().stream().map(AgentAction::id).toList(),
                true
            ),
            List.of()
        );
    }

    private Optional<DeviceGroupDraft> saved(UUID review, OrchestrationPorts.Session session) {
        return Optional.ofNullable(reviews.context(review, session.owner()).get(DRAFT_FIELD)).map(
            value -> mapper.convertValue(value, DeviceGroupDraft.class)
        );
    }

    private DeviceGroupDraft requested(
        IntentPlans.ModelInput input,
        OrchestrationPorts.Session session,
        JsonNode payload,
        List<String> messages
    ) {
        var current = draft(input, session);
        if (payload.path(DeviceGroupSkill.COLUMNS).isNull()) {
            return current.orElseThrow(DeviceGroupWorkflow::listRequired);
        }
        var columns = new ArrayList<DeviceGroupColumn>();
        payload
            .path(DeviceGroupSkill.COLUMNS)
            .forEach(column -> columns.add(DeviceGroupColumn.fromWire(column.asText())));
        var rows = messages
            .stream()
            .map(message ->
                DeviceListParser.parse(
                    message,
                    columns,
                    payload.path(DeviceGroupSkill.HEADER).asBoolean()
                )
            )
            .filter(parsed -> !parsed.isEmpty())
            .findFirst()
            .orElseThrow(DeviceGroupWorkflow::listRequired);
        if (rows.size() > DeviceListParser.MAX_ROWS) {
            throw new DeviceReviewBlocked(
                DeviceReviewBlocked.Reason.DEVICE_LIST_TOO_LONG,
                List.of(),
                String.valueOf(DeviceListParser.MAX_ROWS)
            );
        }
        return new DeviceGroupDraft(rows, Map.of(), null);
    }

    private static DeviceReviewBlocked listRequired() {
        return new DeviceReviewBlocked(DeviceReviewBlocked.Reason.DEVICE_LIST_REQUIRED, List.of());
    }

    private DeviceGroupDraft corrected(
        DeviceGroupDraft draft,
        JsonNode payload,
        List<String> messages,
        DeviceGroupCheck check
    ) {
        var edits = new ArrayList<DeviceGroupDraft.Edit>();
        for (var item : payload.path(DeviceGroupSkill.EDITS)) {
            var kind = DeviceGroupEditKind.valueOf(item.path("kind").asText());
            String column = text(item.path("column"));
            String value = text(item.path("value"));
            if (kind == DeviceGroupEditKind.SET) {
                if (column == null || value == null) {
                    throw correctionRejected();
                }
                boolean supplied = messages.stream().anyMatch(message -> message.contains(value));
                if (!supplied && !catalogueValue(draft, column, value, check)) {
                    throw correctionRejected();
                }
            }
            edits.add(
                new DeviceGroupDraft.Edit(
                    kind,
                    item.path("row").asInt(),
                    column == null ? null : DeviceGroupColumn.fromWire(column),
                    value == null ? null : value.strip()
                )
            );
        }
        try {
            return draft.apply(edits);
        } catch (IllegalArgumentException unknownRow) {
            throw correctionRejected();
        }
    }

    /** Types and protocols are closed choices, so their code can differ from the user's wording. */
    private static boolean catalogueValue(
        DeviceGroupDraft draft,
        String column,
        String value,
        DeviceGroupCheck check
    ) {
        return switch (DeviceGroupColumn.fromWire(column)) {
            case TYPE -> check.catalogueType(draft, value).isPresent();
            case PROTOCOL -> DeviceGroupProtocol.parse(value).isPresent();
            case EXTERNAL_ID, NAME, ENDPOINT, MANUFACTURER, MODEL, IGNORED -> false;
        };
    }

    private static StepPreparationFailure correctionRejected() {
        return new StepPreparationFailure(
            new AssistantProtocol.Diagnostic(
                CORRECTION_CATEGORY,
                CORRECTION_REJECTED,
                AssistantMessages.DEVICE_GROUP_VALUE_NOT_SUPPLIED.text(),
                List.of(),
                true
            )
        );
    }

    private static Map<String, String> typeNames(JsonNode payload, Set<String> catalogue) {
        var names = new LinkedHashMap<String, String>();
        for (var item : payload.path(DeviceGroupSkill.TYPE_NAMES)) {
            String type = item.path("type").asText();
            if (catalogue.contains(type)) {
                names.put(DeviceGroupCheck.key(item.path("value").asText()), type);
            }
        }
        return names;
    }

    private AgentPlan plan(
        IntentPlans.ModelInput input,
        OrchestrationPorts.Session session,
        List<DeviceGroupCheck.Checked> rows,
        AiResolvedModel selected
    ) {
        var actions = rows
            .stream()
            .filter(DeviceGroupCheck.Checked::ready)
            .map(checked ->
                new AgentAction(
                    UUID.randomUUID(),
                    AgentTool.CREATE_DEVICE,
                    checked.row().value(DeviceGroupColumn.NAME),
                    DeviceGroupReviewText.description(checked),
                    true,
                    DeviceGroupCheck.parameters(checked)
                )
            )
            .toList();
        return new AgentPlan(
            UUID.randomUUID(),
            session.owner().userId(),
            input.currentMessage().text(),
            AssistantMessages.DEVICE_GROUP_SUMMARY.text(),
            DeviceGroupReviewText.explanation(rows),
            List.of(AssistantProtocol.VERSION),
            actions,
            clock.instant(),
            selected == null ? null : selected.provider().getProviderType().name(),
            selected == null ? null : selected.provider().getName(),
            selected == null ? null : selected.modelConfig().getModelId(),
            selected == null ? null : selected.provider().getId(),
            selected == null ? null : selected.modelConfig().getId(),
            false
        );
    }

    /** Current message first, then earlier user messages from newest to oldest. */
    private List<String> userMessages(
        IntentPlans.ModelInput input,
        OrchestrationPorts.Session session
    ) {
        UUID conversation = input.state().conversationId();
        var earlier = history
            .recent(
                session,
                conversation,
                history.through(session, conversation),
                HistoryPagePolicy.MAX_MESSAGES
            )
            .stream()
            .filter(message -> message.role() == DialogueMessageRole.USER)
            .map(AssistantProtocol.DialogueMessagesItem::text);
        return Stream.concat(Stream.of(input.currentMessage().text()), earlier).toList();
    }

    private AuthorizedPlanningContext.Prepared catalogue(
        IntentPlans.ModelInput input,
        OrchestrationPorts.Session session
    ) {
        var catalogue = authority.prepare(
            session.user(),
            session.authorization(),
            input.currentMessage().text(),
            Map.of()
        );
        if (!catalogue.scope().equals(session.owner())) {
            throw IntentPlans.reject("DEVICE_GROUP_SESSION_CHANGED");
        }
        return catalogue;
    }

    private DeviceGroupCheck checks(
        OrchestrationPorts.Session session,
        AuthorizedPlanningContext.Prepared catalogue
    ) {
        return new DeviceGroupCheck(
            types(catalogue),
            (name, type) ->
                !authority.existingDevices(name, type, session.authorization()).isEmpty()
        );
    }

    private static Set<String> types(AuthorizedPlanningContext.Prepared catalogue) {
        return catalogue
            .refs()
            .stream()
            .filter(ref -> ref.kind() == PlanningResourceKind.TYPE)
            .map(AuthorizedPlanningContext.ResourceRef::resourceId)
            .collect(Collectors.toUnmodifiableSet());
    }

    private static String text(JsonNode value) {
        return value.isTextual() ? value.asText() : null;
    }
}
