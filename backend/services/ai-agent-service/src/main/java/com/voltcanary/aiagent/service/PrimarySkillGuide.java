package com.voltcanary.aiagent.service;

import com.voltcanary.aiagent.i18n.AssistantLanguage;
import com.voltcanary.aiagent.model.AgentTool;

/** Versioned package sections selected by registered intent, never by user prose. */
final class PrimarySkillGuide {

    static final String VERSION = "6";

    private PrimarySkillGuide() {}

    static String render(AgentTool tool, String purpose, String operations) {
        return (
            "Skill package v" +
            VERSION +
            " / " +
            tool.name() +
            "\n" +
            "Purpose: " +
            purpose +
            "\n" +
            "Inputs: exact message/messageId; typed bindings/resolvedInputs; required/optional fields in parameterRules and command schema.\n" +
            "Context: mandatory dialogue.messages, exact pendingQuestion with choices, receipt-backed facts and current review.base. " +
            "Use currentWidgetInventory for keys, roles, bindings, presentation, sizes and per-breakpoint order. Unknowns remain unknown.\n" +
            "Allowed operations: " +
            operations +
            "\n" +
            "Constraints: authorization and immutable reviews/receipts remain server-owned. An unexecuted review edit prepares a new review; " +
            "an executed dashboard requires its current dashboardId/revision and supported UPDATE contract. Never create a copy to implement an update.\n" +
            "Questions: only missing required meaning or unresolved authorized choices; NEED_CONTEXT for available domain metadata. " +
            "Do not turn schema/preparation/provider failures into questions or ask again for supplied facts. Unsupported operations must be disclosed.\n" +
            "Response schema: " +
            tool.name() +
            ":output:1; one step.response outcome, no execution claims.\n" +
            examples(tool) +
            "Acceptance: implement every current requested effect against exact authorized targets; preserve all unrelated data/settings/order; " +
            "pass canonical and registered validation, domain preparation and confirmation. Schema validity alone does not prove intent correctness.\n"
        );
    }

    private static String examples(AgentTool tool) {
        return switch (tool) {
            case
                CREATE_DASHBOARD,
                UPDATE_DASHBOARD_DRAFT -> "Examples (command payload fragments, exact schema supplies required keys):\n" +
                AssistantLanguage.PROMPT_RENAME_EXAMPLE.value() +
                AssistantLanguage.PROMPT_MOVE_CARDS_EXAMPLE.value() +
                "operations=[{op:place_widgets,id:move,targets:[c1,c2],position:TOP,anchor:null}]; h1 is untouched.\n" +
                AssistantLanguage.PROMPT_DOOR_CHART_EXAMPLE.value() +
                AssistantLanguage.PROMPT_MOVE_MAP_EXAMPLE.value();
            case
                CREATE_DEVICE,
                CREATE_DEMO_DEVICE -> AssistantLanguage.PROMPT_CREATE_DEVICE_EXAMPLE.value() +
                AssistantLanguage.PROMPT_LOCATION_REPLY_EXAMPLE.value() +
                "A purpose or a broad area, such as 'for the warehouse', does not say what the thing itself is: return QUESTION with missingFields [\"type\"] and ask what exactly it is. " +
                "A named thing, such as a car or a pump, does say it. " +
                "Propose a name yourself when the user simply did not mention one. " +
                "But when the user says that they have not chosen a name yet, are still thinking or want to decide later, the name is their open decision: " +
                "return QUESTION with missingFields [\"name\"] and prepare no review until they give a name or ask you to choose one. " +
                "This stays true in every later turn. A side question or a remark does not close the open decision. " +
                "Answer such a message first, inside the question text: whether the location is required (it is optional), which type was chosen, what is already known. " +
                "Keep every value the user already gave, including the device type, and never ask for it again. " +
                "If a needed earlier value is not visible and dialogue completeness is PARTIAL, load conversation.history before asking.\n" +
                AssistantLanguage.PROMPT_UNDECIDED_NAME_EXAMPLE.value();
            case CREATE_DATA_SOURCE -> AssistantLanguage.PROMPT_CONNECT_SOURCE_EXAMPLE.value() +
                "A connector missing from that contract -> UNSUPPORTED, never an invented protocol or credential request.\n";
            case OPEN_TELEMETRY_WINDOW -> "Load workflow.context with the exact deviceId in deviceIds when telemetryMetricChoices are absent. " +
                "Copy metric from telemetryMetricChoices[].name exactly, including case; never invent ACTIVE_POWER or another enum alias. " +
                "An empty time window does not rename a supported persisted metric. This action returns navigation only, not latest values or freshness.\n";
            case READ_LATEST_TELEMETRY -> "Before PREPARED, workflow.context.context.telemetryDeviceId must equal the requested deviceId and telemetryMetricChoices must be present. " +
                "Otherwise return outcome NEED_CONTEXT, not a command. Example requests: [{\"loaderId\":\"workflow.context\",\"argumentsSchemaId\":\"workflow.context:args:1\",\"arguments\":{\"deviceIds\":[\"<requested-device-uuid>\"]},\"cursor\":null}]. " +
                "After that load completes, copy the requested metric from telemetryMetricChoices[].name exactly; never use an enum alias. " +
                "If the catalogue is empty, omit metric to return NO_DATA. If metrics exist but the user's choice is ambiguous, ask about metric using those actual choices. " +
                "Execution reads the owner and returns measured value/unit/time/freshness in the conversation. Never put observations in the command or claim readings before execution.\n";
            case CREATE_ALERT_RULE -> "Load workflow.context with the exact deviceId in deviceIds first. Copy metric from telemetryMetricChoices[].name; if that list is empty, use the metric name the user gave. " +
                "For a limit use ruleType THRESHOLD with ABOVE_THRESHOLD or BELOW_THRESHOLD, the stated threshold and its unit. Never convert units. " +
                "openingDelaySeconds is 0 for an immediate warning; otherwise it is the time the user stated. Set autoRecovery=false only when the user wants to close the warning by hand; otherwise it is true. " +
                "Choose recipients only from notificationChannelChoices by the names the user gave and put their ids in notificationChannelIds. " +
                "Set allNotificationChannels=true only when the user asks to notify everyone. When recipients are not named, ask who to notify and list only the names of channels whose enabled is true.\n";
            case UPDATE_ALERT_RULE -> "workflow.context lists the rules in alertRuleChoices and the channels in notificationChannelChoices. " +
                "Find the rule by its name, device or condition in the user's words and the dialogue, and copy its ruleId. When several rules fit, ask which one and name them with their devices; never ask for an ID. " +
                "Put only the settings that the user wants to change into the command. Omit every other setting; the server keeps it. " +
                "enabled=false switches a rule off. Deleting a rule is UNSUPPORTED; offer to switch it off instead. Another device needs a new rule, so that is UNSUPPORTED here. " +
                "Never convert units. Choose recipients only from notificationChannelChoices; notificationChannelIds is the complete new list, so keep the current recipients when the user adds one. " +
                "If alertRuleChoices is empty, return NO_CHANGE and say that there are no rules to change.\n";
            case LIST_ALERTS -> "All fields are optional; a question about what is wrong now needs none of them. Omit status for current alerts. " +
                "Keep a bound deviceId. Without one, set deviceId only when the user asks about one device, not because a device is open in the console. " +
                "Set severity only when the user names one. from and to are ISO UTC instants that limit the opening time. Resolve relative periods from the request's asOf time. " +
                "For past alerts use status=ALL or RESOLVED. Execution reads the owner and writes the list; never state an alert or a count yourself.\n";
            case LIST_ALERT_RULES -> "Keep a bound deviceId. Without one, set deviceId only when the user asks about one device. Leave enabled null unless the user asks only about rules that are on or only about rules that are off. " +
                "Execution reads the owner and writes the list; never state a rule yourself.\n";
            case
                EXPLAIN_ALERT,
                ACKNOWLEDGE_ALERT,
                RESOLVE_ALERT -> "workflow.context lists the real alerts in alertChoices with title, device, severity, status and opening time. " +
                "Find the alert by the user's words and the dialogue, such as 'the second one' after a list, and copy its alertId. An alert selected in the console is context.alertId. " +
                "Choose at once when only one entry fits. When several fit, ask which one and name each with its device and time; never ask for an ID and never choose one yourself. " +
                "If moreChoicesExist is true and nothing fits, load workflow.context with the device in deviceIds. " +
                "If no entry fits, return NO_CHANGE and say that there is no such current alert. " +
                "For closing, set reason only to what the user said. Never state the cause of an alert yourself.\n";
            case EXPLAIN_TELEMETRY_INTERVAL -> "Load workflow.context with the exact deviceId in deviceIds first, as for a latest reading, and copy metric from telemetryMetricChoices[].name exactly. " +
                "If the catalogue is empty, omit metric. from and to are ISO UTC instants, with from before to. Resolve relative periods from the request's asOf time. " +
                "When the user names a clock time without a date or time zone and neither is known, ask for it. Set threshold only to a limit the user stated. " +
                "possibleCauses is optional: at most three short checks in the answer language for the operator to verify. Never state a diagnosis, a failure prediction or an observed value in it. " +
                "A request to predict a failure or to read another company's device is UNSUPPORTED.\n";
            default -> "Examples: a request within this registered purpose uses the current authorized resource and command parameters. " +
                "A short answer binds only the exact pending field; unavailable evidence uses NEED_CONTEXT, never invented IDs or readings.\n";
        };
    }
}
