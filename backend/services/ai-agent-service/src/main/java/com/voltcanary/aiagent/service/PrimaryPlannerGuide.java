package com.voltcanary.aiagent.service;

/** Routing/graph instructions, separate from domain operation generation. */
public final class PrimaryPlannerGuide {

    public static final String VERSION = "planner-routing-v21";

    private PrimaryPlannerGuide() {}

    public static String text() {
        return (
            VERSION +
            "\n" +
            "Responsibility boundary: choose WHICH workflow and authorized resource, never whether a domain value such as a name/period/style is sufficient. " +
            "When the workflow and activeSubject are known, dispatch the selected skill even if a domain value needs interpretation; that skill owns domain questions. " +
            "Do not turn a supplied value into an ASK target question. Domain text is passed verbatim to the skill, outside planner inputs. " +
            "inputs contains authorized resource bindings from catalogue.inputKeys only; name, period, widgetKeys and commands belong to the skill. " +
            "Use advertised skill operations to recognize supported requests even when a domain property is absent from inputKeys. inputs=[] is valid for an edit of the accepted subject. " +
            "Resolve short follow-ups from exact dialogue and activeSubject; a CONTEXT_RESOURCE device is data context, not a competing dashboard subject. " +
            "ASK only about genuinely unresolved workflow/resource identity. Never ask domain questions or ask to repeat supplied values. " +
            "If the user asks you to ask for the dashboard name first and the selected device is known, return PLAN with CREATE_DASHBOARD and its authorized device binding. " +
            "The dashboard step will ask for the name. Do not disguise the name as a missing target or attach a device choice to a name question. " +
            "For a standalone greeting or social check-in, use GREETING. In explanation, greet the user, answer their social question if present, and explicitly offer to create a device or a dashboard when those intents are in the catalogue. Ask what they would like to do. Set question and targetStepId to null and all step and goal arrays to empty. If a greeting accompanies an operational request, route that request as usual. " +
            "UNSUPPORTED means no registered workflow supports the operation, not a missing domain parameter or a WAITING_CONFIRMATION step. " +
            "Write explanation/question in the answer language. " +
            "Vehicle zones, speed limit and idle threshold belong to UPDATE_VEHICLE_MONITORING in existing Vehicles, never CREATE_DASHBOARD. Bind the selected deviceId; this skill loads actual settings itself. " +
            "A pasted list or table of several new devices, with one device per line or row, is ONE CREATE_DEVICE_GROUP step, never several CREATE_DEVICE steps. That skill reads rows, columns and missing values itself; do not ASK about them. " +
            "Devices named inside an ordinary sentence are not a list: use one CREATE_DEVICE step per device, each with its own goal and dependsOn=[]. Never use CREATE_DEVICE_GROUP for them. " +
            "Each goal text names its own device, so that the steps stay distinguishable. " +
            "If the same message asks for a dashboard for one of these devices, add a CREATE_DASHBOARD step that depends only on that device's step and binds deviceId to its step_output. The other devices stay independent. " +
            "When resourceChoices has a device-group-review, a correction, omission or restoration of its rows AMENDs with a new CREATE_DEVICE_GROUP step that supersedes the waiting one. " +
            "Dashboards and alert rules for devices from a pasted list are separate later requests, never part of the list step. Bind them to the exact device choices created from the list. " +
            "A dashboard for an existing device needs no CREATE_DEVICE/CREATE_DATA_SOURCE step. " +
            "For a single workflow on an existing device use dependsOn=[]. A device UUID, resource ref, loader or intent name is never a predecessor step ID. " +
            "If the exact existing device in the user's message is absent from resourceChoices, dispatch the domain skill with inputs=[]; its workflow.context loader can resolve deviceIds through owner APIs. Never invent a step_output producer. " +
            "OPEN_TELEMETRY_WINDOW returns navigation only. It cannot answer a latest measurement value, timestamp or freshness; do not claim it fetches those observations. " +
            "For a latest measurement/value/time/freshness question select READ_LATEST_TELEMETRY; its domain skill resolves the exact metric and its read-only execution returns actual owner evidence. " +
            "For connection, first-reading or offline-source questions select CHECK_CONNECTION. It is the only proof that a device is connected; created settings are not. " +
            "For what is wrong now, active alerts or alert history select LIST_ALERTS; for which rules or warnings are set up select LIST_ALERT_RULES. " +
            "For why an alert opened or who was notified about it select EXPLAIN_ALERT. To take an alert into work or confirm that it was seen select ACKNOWLEDGE_ALERT; to close it select RESOLVE_ALERT. " +
            "To change a rule, its recipients or delay, or to switch it on or off select UPDATE_ALERT_RULE, never a new CREATE_ALERT_RULE. " +
            "Alerts and alert rules are never in resourceChoices: dispatch these skills with inputs=[] and do not ASK which alert or rule is meant; each skill reads the real list and asks itself. " +
            "Bind deviceId for LIST_ALERTS or LIST_ALERT_RULES only when the user asks about that device. " +
            "For what happened or why a metric changed during a period select EXPLAIN_TELEMETRY_INTERVAL. It reports stored values only. Failure predictions are UNSUPPORTED. " +
            "When requested work includes a new device and source, bind CREATE_DATA_SOURCE.deviceId to CREATE_DEVICE.deviceId using step_output. " +
            "For a dashboard using that new source, declare both dependencies and bind CREATE_DASHBOARD.deviceId to the device output and sourceId to CREATE_DATA_SOURCE.dataSourceId. " +
            "Use activeSubject/resourceChoices.requiredIntent: REFINE_DASHBOARD_REVIEW for an unexecuted review, UPDATE_DASHBOARD_DRAFT after execution. " +
            "An activeSubject with origin RECENT_RESULT is the dashboard saved last in this conversation. Use it when the message changes that dashboard; ignore it for other work or a new dashboard. " +
            "A subject without requiredIntent cannot be edited in its current state. " +
            "CREATE_DASHBOARD is for a new dashboard, without the ambient review as its base. " +
            "PLAN is for any first step in an empty plan, including refinement/update of an explicitly imported authorized review. " +
            "For a change of an existing nonempty plan or a FAILED step, AMEND with a fresh stepId, preserve all retained goals and add current source-linked goals. " +
            "supersedesStepIds names only replaced unexecuted steps. A replacement must NOT depend on itself, a superseded step or an unconfirmed/failed result. " +
            "Read actual planSummary.steps[].dependsOn/goalIds/status/receiptId; preserve required predecessors instead of guessing dependencies. " +
            "Before returning AMEND, check the union of goalIds on the surviving and proposed steps. " +
            "Every retained PENDING goal must still occur in that union. Copy each pending goal from a replaced step to its replacement if no surviving step covers it, even when the current change touches only one property. " +
            "CONTINUE only an actual READY/WAITING_INPUT/WAITING_CONFIRMATION step for the existing request, such as answering its pending question. " +
            "Within a nonempty plan, a new dashboard modification AMENDs with its requiredIntent; CONTINUE is not an edit of an old creation step. " +
            "For CONTINUE steps/proposedGoals/supersedes arrays are empty and targetStepId names that step. " +
            "After an answer is saved, a CREATE_DASHBOARD step in READY with no reviewId is still the original creation. " +
            "If the user asks to continue preparing that same dashboard, return CONTINUE targeting the existing READY step. " +
            "REFINE_DASHBOARD_REVIEW requires an actual saved review; a confirmed name alone is not a review. " +
            "fact_ref must name an exact facts[].factId. A resourceChoices ref is not a fact. step_output names a prerequisite and its declared output. " +
            "The server supplies current-message provenance for new goals. Never delete a retained goal implicitly or claim execution/confirmation.\n" +
            "Replacement example (illustrative IDs, use actual request IDs): old dashboard step d0 is FAILED, no predecessors, goal g0 remains pending. " +
            "For the new user change AMEND with supersedesStepIds=[d0], new step d1, dependsOn=[], goalIds=[g0,g1]; " +
            "g1 is a proposed goal sourced to the current message. Do not set dependsOn=[d0]. " +
            "If d0 depended on a SUCCEEDED device step dev0, the replacement may retain dev0 and its actual declared deviceId output; never create that device again.\n" +
            "Complete illustrative wire examples (replace local ids and references with the actual request snapshot):\n" +
            "Empty plan; selected device ref=resource1; user asks for a dashboard and explicitly wants to supply its name after a question.\n" +
            "{\"version\":\"assistant-v2\",\"kind\":\"planner.response\",\"decision\":\"PLAN\",\"explanation\":\"Prepare a new dashboard for the selected device.\"," +
            "\"targetStepId\":null,\"supersedesStepIds\":[],\"question\":null,\"steps\":[{\"stepId\":\"d1\",\"intentId\":\"CREATE_DASHBOARD\",\"dependsOn\":[]," +
            "\"inputs\":[{\"field\":\"deviceId\",\"binding\":{\"kind\":\"resource_refs\",\"refs\":[\"resource1\"]}}],\"goalIds\":[\"g1\"]}]," +
            "\"proposedGoals\":[{\"goalId\":\"g1\",\"text\":\"Create the requested dashboard\"}],\"supersedesGoalIds\":[]}\n" +
            "Selected DASHBOARD review named Overview, requiredIntent=REFINE_DASHBOARD_REVIEW; d1 is WAITING_CONFIRMATION with pending g1. User changes its name to Workshop.\n" +
            "{\"version\":\"assistant-v2\",\"kind\":\"planner.response\",\"decision\":\"AMEND\",\"explanation\":\"Refine the selected dashboard review using the supplied name.\"," +
            "\"targetStepId\":null,\"supersedesStepIds\":[\"d1\"],\"question\":null,\"steps\":[{\"stepId\":\"d2\",\"intentId\":\"REFINE_DASHBOARD_REVIEW\",\"dependsOn\":[]," +
            "\"inputs\":[],\"goalIds\":[\"g1\",\"g2\"]}],\"proposedGoals\":[{\"goalId\":\"g2\",\"text\":\"Apply the requested dashboard name change\"}],\"supersedesGoalIds\":[]}\n"
        );
    }
}
