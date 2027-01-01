package com.voltcanary.aiagent.service;

import com.voltcanary.aiagent.i18n.AssistantLanguage;
import com.voltcanary.aiagent.i18n.AssistantMessages;
import com.voltcanary.aiagent.model.AgentAction;
import com.voltcanary.aiagent.model.AgentPlan;
import com.voltcanary.aiagent.model.AgentTool;
import com.voltcanary.aiagent.model.PlanningFailure;
import com.voltcanary.aiagent.orchestration.contract.PlanningResourceKind;
import com.voltcanary.aiagent.port.DeviceIntegration;
import com.voltcanary.aiagent.service.AuthorizedPlanningContext.Prepared;
import com.voltcanary.aiagent.service.AuthorizedPlanningContext.ResourceRef;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.MatchResult;
import java.util.regex.Pattern;
import org.springframework.stereotype.Component;

/** Resolves a small intent into one ordinary domain command; model maps never become HTTP commands. */
@Component
public class DeviceCreationCompiler {

    private static final int SINGLE_RESOURCE_ACTION = 1;
    private static final int UNIQUE_RESOURCE_MATCH = 1;
    private static final int MAX_DEVICE_NAME_CHARACTERS = 255;

    public record CreateDeviceIntent(
        String name,
        String deviceTypeRef,
        String locationRef,
        String manufacturer,
        String model
    ) {}

    private static final Set<String> FIELDS = Set.of(
        "name",
        "deviceTypeRef",
        "locationRef",
        "manufacturer",
        "model",
        "type",
        "locationId"
    );
    private static final Pattern RESOURCE_ID = Pattern.compile(
        "(?i)[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}"
    );
    private static final Pattern MULTIPLE = Pattern.compile(
        AssistantLanguage.PATTERN_MULTIPLE_DEVICES.value()
    );
    private static final Pattern UNSAFE = Pattern.compile(
        AssistantLanguage.PATTERN_DEVICE_UNSAFE_REQUEST.value()
    );

    public AgentPlan compile(AgentPlan plan, Prepared context) {
        String original = String.valueOf(
            context.context().getOrDefault("originalDeviceRequest", plan.userMessage())
        );
        if (
            plan
                .actions()
                .stream()
                .anyMatch(action -> action.tool() == AgentTool.CREATE_DEMO_DEVICE) &&
            !plan
                .userMessage()
                .toLowerCase(Locale.ROOT)
                .matches(AssistantLanguage.PATTERN_DEMO_REQUEST.value())
        ) {
            return question(
                plan,
                AssistantMessages.SPECIFY_REAL_DEVICE_CREATION_DEMO_AND_SIMULATION_REQUIRE_A.text()
            );
        }
        var creates = plan
            .actions()
            .stream()
            .filter(action -> action.tool() == AgentTool.CREATE_DEVICE)
            .toList();
        if (creates.isEmpty()) {
            return plan;
        }
        if (
            creates.size() != SINGLE_RESOURCE_ACTION ||
            plan.actions().size() != SINGLE_RESOURCE_ACTION ||
            MULTIPLE.matcher(original).find()
        ) {
            return question(
                plan,
                AssistantMessages.THE_FIRST_STEP_CREATES_ONE_DEVICE_CHOOSE_ONE_NAME.text()
            );
        }
        if (UNSAFE.matcher(plan.userMessage()).find()) {
            return question(
                plan,
                AssistantMessages.CREATION_OF_ONE_PERSONAL_DEVICE_IS_SUPPORTED_WITHOUT_PERMISSION.text()
            );
        }
        if (namesUnavailableResource(plan.userMessage(), context)) {
            return question(
                plan,
                AssistantMessages.SELECT_AN_AVAILABLE_PERSONAL_LOCATION_FROM_THE_CATALOG_THE.text()
            );
        }
        AgentAction proposed = creates.getFirst();
        if (!FIELDS.containsAll(proposed.parameters().keySet())) {
            return PlanningFailure.PREPARATION_FAILED.mark(
                replace(
                    plan,
                    AssistantMessages.UNABLE_TO_PREPARE_CHANGES.text(),
                    AssistantMessages.UNABLE_TO_VERIFY_THE_MODEL_PARAMETERS_NO_DEVICE_WAS.text(),
                    List.of()
                )
            );
        }
        var intent = intent(proposed.parameters(), context.context());
        if (
            intent.name() == null ||
            intent.name().isBlank() ||
            intent.name().length() > MAX_DEVICE_NAME_CHARACTERS ||
            !explicitName(plan.userMessage(), context.context(), intent.name())
        ) {
            return question(
                plan,
                AssistantMessages.WHAT_SHOULD_THE_DEVICE_BE_CALLED_SUPPLY_A_QUOTED.text()
            );
        }
        ResourceRef type = resolve(
            context.refs(),
            PlanningResourceKind.TYPE,
            intent.deviceTypeRef()
        );
        if (type == null) {
            return question(
                plan,
                AssistantMessages.SELECT_A_DEVICE_TYPE_FROM_THE_AVAILABLE_CATALOG.text() +
                    choices(context.refs(), PlanningResourceKind.TYPE)
            );
        }
        ResourceRef location =
            intent.locationRef() == null
                ? null
                : resolve(context.refs(), PlanningResourceKind.LOCATION, intent.locationRef());
        if (intent.locationRef() != null && location == null) {
            return question(
                plan,
                AssistantMessages.SPECIFY_A_PERSONAL_CATALOG_LOCATION.text() +
                    choices(context.refs(), PlanningResourceKind.LOCATION)
            );
        }
        Map<String, Object> parameters = new LinkedHashMap<>();
        parameters.put("name", intent.name().trim());
        parameters.put("type", type.resourceId());
        Map<String, Object> connection;
        try {
            connection = context.context().containsKey("deviceSetupCapabilities")
                ? DeviceConnectionIntent.hsl(original)
                : Map.of();
        } catch (IllegalArgumentException ambiguous) {
            return question(
                plan,
                AssistantMessages.SPECIFY_ONE_HSL_VEHICLE_IN_THE_FORMAT_0012_02512.text()
            );
        }
        if (!connection.isEmpty()) {
            if (!DeviceIntegration.VEHICLE_TYPE.equals(type.resourceId())) {
                return question(
                    plan,
                    AssistantMessages.HSL_REQUIRES_THE_VEHICLE_TYPE_SPECIFY_THE_DEVICE_TYPE.text()
                );
            }
            parameters.put("connection", connection);
        }
        if (location != null) {
            parameters.put("locationId", location.resourceId());
            parameters.put("locationName", location.summary().getOrDefault("name", ""));
        }
        putExplicit(
            parameters,
            "manufacturer",
            intent.manufacturer(),
            plan.userMessage(),
            context.context()
        );
        putExplicit(parameters, "model", intent.model(), plan.userMessage(), context.context());
        AgentAction compiled = new AgentAction(
            proposed.id(),
            AgentTool.CREATE_DEVICE,
            AssistantMessages.CREATE.text() + intent.name().trim() + "»",
            description(type, location, parameters, connection),
            true,
            Map.copyOf(parameters)
        );
        return replace(
            plan,
            AssistantMessages.PERSONAL_DEVICE_CREATION.text(),
            connection.isEmpty()
                ? AssistantMessages.REVIEW_THE_NAME_TYPE_AND_LOCATION_BEFORE_CREATION_A.text()
                : AssistantMessages.REVIEW_THE_DEVICE_AND_HSL_VEHICLE_AFTER_CONFIRMATION_THE.text(),
            List.of(compiled)
        );
    }

    private static boolean namesUnavailableResource(String message, Prepared context) {
        return RESOURCE_ID.matcher(message)
            .results()
            .map(MatchResult::group)
            .anyMatch(id ->
                context
                    .refs()
                    .stream()
                    .noneMatch(ref -> ref.resourceId().equalsIgnoreCase(id))
            );
    }

    /** Values the user already confirmed take the place of the ones the model proposed. */
    private CreateDeviceIntent intent(Map<String, Object> proposed, Map<String, Object> known) {
        return new CreateDeviceIntent(
            known.get("name") instanceof String name ? name : text(proposed, "name"),
            known.get("type") instanceof String knownType
                ? knownType
                : first(proposed, "deviceTypeRef", "type"),
            first(proposed, "locationRef", "locationId"),
            known.get("manufacturer") instanceof String manufacturer
                ? manufacturer
                : text(proposed, "manufacturer"),
            known.get("model") instanceof String model ? model : text(proposed, "model")
        );
    }

    private static String description(
        ResourceRef type,
        ResourceRef location,
        Map<String, Object> parameters,
        Map<String, Object> connection
    ) {
        return (
            AssistantMessages.TYPE.text() +
            type.summary().getOrDefault("displayName", type.resourceId()) +
            (location == null
                ? AssistantMessages.NO_LOCATION.text()
                : AssistantMessages.LOCATION.text() + location.summary().getOrDefault("name", "")) +
            (parameters.containsKey("manufacturer")
                ? AssistantMessages.MANUFACTURER.text() + parameters.get("manufacturer") + "."
                : AssistantMessages.MANUFACTURER_NOT_SPECIFIED.text()) +
            (parameters.containsKey("model")
                ? AssistantMessages.MODEL.text() + parameters.get("model") + "."
                : AssistantMessages.MODEL_NOT_SPECIFIED.text()) +
            (connection.isEmpty()
                ? AssistantMessages.PERSONAL_DEVICE_SOURCE_CONNECTION_IS_THE_NEXT_STEP.text()
                : AssistantMessages.CONNECT_REAL_HSL.text() +
                  connection.get("mode") +
                  " " +
                  connection.get("vehicleKey") +
                  AssistantMessages.THROUGH_API_REST_AND_CHECK_INCOMING_DATA_SIMULATION_IS.text())
        );
    }

    private boolean explicitName(String message, Map<String, Object> context, String name) {
        if (name.equals(context.get("name"))) {
            return true;
        }
        if (
            context.get("clarificationAnswers") instanceof List<?> answers && answers.contains(name)
        ) {
            return true;
        }
        String folded = message.toLowerCase(Locale.ROOT);
        String value = name.toLowerCase(Locale.ROOT);
        if (
            folded.contains("«" + value + "»") ||
            folded.contains("\"" + value + "\"") ||
            folded.contains("'" + value + "'")
        ) {
            return true;
        }
        var marker = Pattern.compile(
            AssistantLanguage.PATTERN_DEVICE_NAMING_PREFIX.value()
        ).matcher(message);
        return (
            marker.find() &&
            message.substring(marker.end()).toLowerCase(Locale.ROOT).contains(value)
        );
    }

    private ResourceRef resolve(List<ResourceRef> refs, PlanningResourceKind kind, String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        var matches = refs
            .stream()
            .filter(
                ref ->
                    ref.kind() == kind &&
                    (ref.ref().equals(value) ||
                        ref.resourceId().equalsIgnoreCase(value) ||
                        ref
                            .summary()
                            .values()
                            .stream()
                            .anyMatch(label -> label.toString().equalsIgnoreCase(value)))
            )
            .toList();
        // The same resource may occur as selected context and catalogue entry; that is not ambiguity.
        var ids = matches.stream().map(ResourceRef::resourceId).distinct().toList();
        return ids.size() == UNIQUE_RESOURCE_MATCH ? matches.getFirst() : null;
    }

    private String choices(List<ResourceRef> refs, PlanningResourceKind kind) {
        return refs
            .stream()
            .filter(ref -> ref.kind() == kind)
            .map(ref ->
                ref
                    .summary()
                    .getOrDefault(
                        "displayName",
                        ref.summary().getOrDefault("name", ref.resourceId())
                    )
                    .toString()
            )
            .distinct()
            .reduce((left, right) -> left + ", " + right)
            .orElse(AssistantMessages.NO_AVAILABLE_CHOICES.text());
    }

    private void putExplicit(
        Map<String, Object> target,
        String key,
        String value,
        String message,
        Map<String, Object> context
    ) {
        String cue = key.equals("manufacturer")
            ? AssistantLanguage.PATTERN_MANUFACTURER_FIELD.value()
            : AssistantLanguage.PATTERN_MODEL_FIELD.value();
        var marker = Pattern.compile("(?iu)(?:" + cue + ")\\s*[:=]?\\s*").matcher(message);
        boolean supplied =
            value != null &&
            (value.equals(context.get(key)) ||
                (marker.find() &&
                    message
                        .substring(marker.end())
                        .toLowerCase(Locale.ROOT)
                        .contains(value.toLowerCase(Locale.ROOT))));
        if (
            value != null &&
            !value.isBlank() &&
            value.length() <= MAX_DEVICE_NAME_CHARACTERS &&
            !value.matches(AssistantLanguage.PATTERN_UNKNOWN_ANSWER.value()) &&
            supplied
        ) {
            target.put(key, value.trim());
        }
    }

    private String first(Map<String, Object> values, String primary, String alternate) {
        return text(values, primary) != null ? text(values, primary) : text(values, alternate);
    }

    private String text(Map<String, Object> values, String key) {
        return values.get(key) instanceof String value && !value.isBlank() ? value : null;
    }

    private AgentPlan question(AgentPlan plan, String question) {
        return replace(plan, AssistantMessages.CLARIFICATION_REQUIRED.text(), question, List.of());
    }

    public AgentPlan duplicateReview(AgentPlan plan, boolean duplicate) {
        if (!duplicate) {
            return plan;
        }
        return replace(
            plan,
            plan.summary(),
            plan.explanation() +
                AssistantMessages.A_DEVICE_WITH_THIS_NAME_ALREADY_EXISTS_CONFIRMATION_CREATES.text(),
            plan.actions()
        );
    }

    private AgentPlan replace(
        AgentPlan plan,
        String summary,
        String explanation,
        List<AgentAction> actions
    ) {
        return new AgentPlan(
            plan.id(),
            plan.userId(),
            plan.userMessage(),
            summary,
            explanation,
            plan.safetyNotes(),
            actions,
            plan.createdAt(),
            plan.providerType(),
            plan.providerName(),
            plan.modelId(),
            plan.providerId(),
            plan.modelConfigId(),
            plan.fallbackUsed()
        );
    }
}
