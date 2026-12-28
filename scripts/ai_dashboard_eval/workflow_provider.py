"""Deterministic workflow provider; owns protocol responses and expected call ledger."""
from collections import deque
from copy import deepcopy
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
import json
import threading
import uuid
import traceback

class Provider(ThreadingHTTPServer):
    def __init__(self, port, call_limit):
        super().__init__(("0.0.0.0", port), Handler)
        self.expected = deque()
        self.calls = 0
        self.call_limit = call_limit
        self.errors = []
        self.lock = threading.Lock()
        self.created_name = ""
        self.edited_name = ""
        self.device_proposal = {}
        self.chain_source_id = None
        self.switch_device_label = None
        self.last_phase = None
        self.simulator_command = None
        self.mapping_command = None
        self.table_command = None
        self.registry_digest = None
        self.hsl_key = "9999-" + str(uuid.uuid4().int % 100000).zfill(5)

    def expect(self, *phases):
        with self.lock:
            if self.expected:
                raise AssertionError("Previous provider phases not consumed")
            self.expected.extend(phases)

    def proposal(self, request):
        with self.lock:
            self.calls += 1
            if self.calls > self.call_limit or not self.expected:
                raise AssertionError("Unexpected provider call; no automatic fixture retry")
            phase = self.expected.popleft()
            self.last_phase = phase
        current = json.loads(request["messages"][-1]["content"])
        if "formatCorrection" in current:
            raise AssertionError("Fixture contract failed; correction must not rescue the smoke")
        root = {"version": "assistant-v2"}
        if phase in ("consult_delegate", "consult_load", "consult_child", "consult_join", "consult_loaded"):
            assert current["kind"] == "consultation.assignment"
            reply = {key: current[key] for key in ("taskId", "attemptId", "requirementsRevision", "readSetDigest")}
            if phase == "consult_delegate":
                child, = current["capabilities"]["delegates"]
                return {**reply, "outcome": "DELEGATE", "requests": [{"parentTaskId": current["taskId"],
                        "requestKey": "readability", "skillId": child["skillId"], "skillVersion": child["skillVersion"],
                        "goalIds": current["goalIds"], "requirementsRevision": current["requirementsRevision"],
                        "inputRefs": [], "question": "Assess readability", "resultSchemaId": child["resultSchemaId"]}]}
            if phase == "consult_load":
                loader, = current["capabilities"]["loaders"]
                return {**reply, "outcome": "NEED_DATA", "requests": [{"loaderId": loader["loaderId"],
                        "argumentsSchemaId": loader["argumentsSchemaId"], "arguments": {}}]}
            if phase == "consult_child":
                assert current["skillId"] == "name-readability"
            if phase == "consult_join":
                assert current["childResults"][0]["payload"]["assessment"] == "Readable"
            if phase == "consult_loaded":
                assert current["loaderResults"][0]["deviceLabels"]
            return {**reply, "outcome": "ANSWER", "payload": {"assessment": "Readable"},
                    "evidenceRefs": [], "unresolvedSlotIds": []}
        if phase == "consult_question":
            assert current["kind"] == "consultation.assignment"
            slot, = current["slots"]
            assert slot["status"] == "UNKNOWN"
            return {**{key: current[key] for key in ("taskId", "attemptId", "requirementsRevision", "readSetDigest")},
                    "outcome": "NEED_USER", "questions": [{"text": "Как назвать дашборд?", "reason": "Name is missing",
                    "slotIds": [slot["id"]], "choices": [], "evidenceRefs": []}]}
        if phase == "consult_name":
            assert current["kind"] == "consultation.assignment"
            assert [slot["value"]["value"] for slot in current["slots"]] == [self.created_name]
            return {**{key: current[key] for key in ("taskId", "attemptId", "requirementsRevision", "readSetDigest")},
                    "outcome": "ANSWER", "payload": {"assessment": "Confirmed display label"},
                    "evidenceRefs": [], "unresolvedSlotIds": []}
        if phase.startswith("plan"):
            assert current["kind"] == "planner.request"
            goal_id = f"fixture-goal-{self.calls}"
            if phase == "plan_chat_edit":
                # A terminal creation plan is retained in history; editing starts a fresh graph.
                assert current["planSummary"]["steps"] == []
                assert current["supersedableStepIds"] == []
                assert current["activeSubject"]["requiredIntent"] == "UPDATE_DASHBOARD_DRAFT"
                available = {intent["intentId"] for intent in current["catalogue"]}
                assert "UPDATE_DASHBOARD_DRAFT" in available
                assert not {"REFINE_DASHBOARD_REVIEW", "CREATE_DASHBOARD"} & available
                assert current["inputBindingTypes"]["UPDATE_DASHBOARD_DRAFT"]["deviceId"] == "device-id"
                assert current["inputBindingTypes"]["UPDATE_DASHBOARD_DRAFT"]["deviceIds"] == "array"
                dashboard_facts = [fact["factId"] for fact in current["facts"] if fact["field"] == "dashboardId"]
                assert dashboard_facts and all(current["factBindingTypes"][identifier] == "dashboard-id" for identifier in dashboard_facts)
                return {**root, "kind": "planner.response", "decision": "PLAN", "explanation": "Edit the retained created dashboard",
                        "targetStepId": None, "supersedesStepIds": [], "question": None, "supersedesGoalIds": [],
                        "proposedGoals": [{"goalId": goal_id, "text": "Rename the created dashboard"}],
                        "steps": [{"stepId": "rename", "intentId": "UPDATE_DASHBOARD_DRAFT",
                                   "dependsOn": [], "inputs": [], "goalIds": [goal_id]}]}
            if phase in ("plan_mapping", "plan_table"):
                intent, goal = {
                    "plan_mapping": ("APPLY_SOURCE_MAPPING", "Map the selected Boolean field"),
                    "plan_table": ("CREATE_NATIVE_TABLE", "Create the requested native table"),
                }[phase]
                return {**root, "kind": "planner.response", "decision": "PLAN", "explanation": goal,
                        "targetStepId": None, "supersedesStepIds": [], "question": None, "supersedesGoalIds": [],
                        "proposedGoals": [{"goalId": goal_id, "text": goal}],
                        "steps": [{"stepId": "resource", "intentId": intent, "dependsOn": [],
                                   "inputs": [], "goalIds": [goal_id]}]}
            if phase in ("plan_simulator", "plan_latest"):
                intent, payload = self.simulator_command
                inputs = []
                if "deviceId" in payload and phase != "plan_latest":
                    selected, = [choice["ref"] for choice in current["resourceChoices"] if choice["kind"] == "device"]
                    inputs.append({"field": "deviceId", "binding": {"kind": "resource_refs", "refs": [selected]}})
                return {**root, "kind": "planner.response", "decision": "PLAN", "explanation": "Prepare the requested fixture workflow",
                        "targetStepId": None, "supersedesStepIds": [], "question": None, "supersedesGoalIds": [],
                        "proposedGoals": [{"goalId": goal_id, "text": "Perform the requested fixture workflow"}],
                        "steps": [{"stepId": "simulator", "intentId": intent, "dependsOn": [],
                                   "inputs": inputs,
                                   "goalIds": [goal_id]}]}
            if phase == "plan_chain":
                def output(field, step, key):
                    return {"field": field, "binding": {"kind": "step_output", "stepId": step, "outputKey": key}}
                return {**root, "kind": "planner.response", "decision": "PLAN", "explanation": "Prepare dependent fixture",
                        "targetStepId": None, "supersedesStepIds": [], "question": None, "supersedesGoalIds": [],
                        "proposedGoals": [{"goalId": goal_id, "text": "Create the device, source and dashboard"}],
                        "steps": [
                            {"stepId": "device", "intentId": "CREATE_DEVICE", "dependsOn": [], "inputs": [], "goalIds": [goal_id]},
                            {"stepId": "source", "intentId": "CREATE_DATA_SOURCE", "dependsOn": ["device"],
                             "inputs": [output("deviceId", "device", "deviceId")], "goalIds": [goal_id]},
                            {"stepId": "dashboard", "intentId": "CREATE_DASHBOARD", "dependsOn": ["device", "source"],
                             "inputs": [output("deviceId", "device", "deviceId"), output("sourceId", "source", "dataSourceId")],
                             "goalIds": [goal_id]}]}
            if phase in ("plan_device", "plan_source"):
                source = phase == "plan_source"
                inputs = [{"field": "deviceId", "binding": {"kind": "resource_refs",
                           "refs": [x["ref"] for x in current["resourceChoices"] if x["kind"] == "device"]}}] if source else []
                return {**root, "kind": "planner.response", "decision": "PLAN", "explanation": "Create fixture device",
                        "targetStepId": None, "supersedesStepIds": [], "question": None,
                        "steps": [{"stepId": "source" if source else "device",
                                   "intentId": "CREATE_DATA_SOURCE" if source else "CREATE_DEVICE", "dependsOn": [],
                                   "inputs": inputs, "goalIds": [goal_id]}],
                        "proposedGoals": [{"goalId": goal_id, "text": "Create the requested device"}], "supersedesGoalIds": []}
            intent = {"plan_create": "CREATE_DASHBOARD", "plan_pair": "CREATE_DASHBOARD",
                      "plan_switch": "CREATE_DASHBOARD", "plan_refine": "REFINE_DASHBOARD_REVIEW",
                      "plan_edit": "UPDATE_DASHBOARD_DRAFT"}[phase]
            if phase == "plan_refine":
                available = {item["intentId"] for item in current["catalogue"]}
                assert "REFINE_DASHBOARD_REVIEW" in available
                assert not {"UPDATE_DASHBOARD_DRAFT", "CREATE_DASHBOARD"} & available
            selected = [x["ref"] for x in current["resourceChoices"] if x["kind"] == "device"]
            assert selected, "Actual authorized device choices required"
            if phase in ("plan_switch", "plan_pair"):
                assert len(selected) == 2
            if phase == "plan_switch":
                selected = [x["ref"] for x in current["resourceChoices"]
                            if x["kind"] == "device" and x["label"] == self.switch_device_label]
                assert len(selected) == 1
            return {**root, "kind": "planner.response", "decision": "PLAN", "explanation": "Isolated workflow fixture",
                    "targetStepId": None, "supersedesStepIds": [], "question": None,
                    "steps": [{"stepId": "dashboard", "intentId": intent, "dependsOn": [],
                               "inputs": [{"field": "deviceIds", "binding": {"kind": "resource_refs", "refs": selected}}],
                               "goalIds": [goal_id]}],
                    "proposedGoals": [{"goalId": goal_id, "text": "Create or edit the selected synthetic dashboard"}],
                    "supersedesGoalIds": []}
        assert current["kind"] == "step.request"
        root.update(kind="step.response", explanation="Deterministic integration fixture")
        if phase == "table":
            assert current["intentId"] == "CREATE_NATIVE_TABLE"
            workflow = next(item["data"]["context"] for item in current["loadResults"]
                            if item["loaderId"] == "workflow.context")
            assert workflow["registryDigest"] == self.registry_digest and not workflow["ruleExecutionReady"]
            return {**root, "outcome": "PREPARED", "command": {"schemaId": "CREATE_NATIVE_TABLE:command:1",
                    "schemaVersion": "1", "payload": self.table_command}}
        if phase == "mapping":
            assert current["intentId"] == "APPLY_SOURCE_MAPPING"
            workflow = next(item["data"]["context"] for item in current["loadResults"]
                            if item["loaderId"] == "workflow.context")
            assert workflow["schemaRevision"] == 1
            assert self.mapping_command["fieldId"] in {field["id"] for field in workflow["fields"]}
            return {**root, "outcome": "PREPARED", "command": {"schemaId": "APPLY_SOURCE_MAPPING:command:1",
                    "schemaVersion": "1", "payload": self.mapping_command}}
        if phase == "latest_context":
            return {**root, "outcome": "NEED_CONTEXT", "explanation": "Load the explicitly requested device before preparing the workflow",
                    "requests": [{"loaderId": "workflow.context", "argumentsSchemaId": "workflow.context:args:1",
                                  "arguments": {"deviceIds": [self.simulator_command[1]["deviceId"]]}, "cursor": None}]}
        if phase == "simulator":
            intent, payload = self.simulator_command
            assert current["intentId"] == intent
            if intent == "READ_LATEST_TELEMETRY":
                workflow = next(item["data"]["context"] for item in current["loadResults"]
                                if item["loaderId"] == "workflow.context"
                                and item["data"]["context"].get("telemetryDeviceId") == payload["deviceId"])
                assert workflow["telemetryDeviceId"] == payload["deviceId"]
                assert payload["metric"] in {item["name"] for item in workflow["telemetryMetricChoices"]}
            return {**root, "outcome": "PREPARED", "command": {"schemaId": intent + ":command:1",
                    "schemaVersion": "1", "payload": payload}}
        if phase == "source":
            assert current["intentId"] == "CREATE_DATA_SOURCE"
            return {**root, "outcome": "PREPARED", "command": {"schemaId": "CREATE_DATA_SOURCE:command:1",
                    "schemaVersion": "1", "payload": {"provider": "HSL_HFP", "mode": "bus",
                    "vehicleKey": self.hsl_key, "deviceId": current["contract"]["resolvedInputs"]["deviceId"]}}}
        if phase == "device":
            assert current["intentId"] == "CREATE_DEVICE"
            workflow = next(x["data"]["context"] for x in current["loadResults"] if x["loaderId"] == "workflow.context")
            payload = dict(self.device_proposal)
            assert payload["type"] in {entry["code"] for entry in workflow["deviceTypes"]}
            if "locationId" in payload:
                assert workflow["locationId"] == payload["locationId"]
                payload["locationId"] = workflow["location"]["ref"]
            return {**root, "outcome": "PREPARED", "command": {"schemaId": "CREATE_DEVICE:command:1",
                    "schemaVersion": "1", "payload": payload}}
        if phase == "question":
            # The question's structured missing field selects the consultation.
            return {**root, "outcome": "QUESTION", "question": {"text": "Какой текст показать сверху?",
                    "missingFields": ["name"], "choices": []}}
        if phase == "fail":
            return {**root, "outcome": "UNSUPPORTED", "diagnostic": {"category": "INVALID_PLAN",
                    "code": "FIXTURE_PARTIAL_FAILURE", "message": "Controlled planning failure; saved draft must remain unchanged",
                    "fieldPaths": [], "retriable": False}}
        intent = current["intentId"]
        if phase == "chain_dashboard":
            assert intent == "CREATE_DASHBOARD"
            assert current["contract"]["resolvedInputs"]["sourceId"] == self.chain_source_id
            workflow = next(x["data"]["context"] for x in current["loadResults"] if x["loaderId"] == "workflow.context")
            assert workflow.get("selectedDashboardSourceRef")
            return {**root, "outcome": "PREPARED", "command": {"schemaId": intent + ":command:2",
                    "schemaVersion": "2", "payload": {"protocol": "dashboard-operations-v1", "dashboardPeriod": "LAST_1_HOUR",
                    "operations": [{"id": "name", "op": "rename_dashboard", "name": self.created_name + " chain"},
                                   {"id": "note", "op": "add_note", "title": "Waiting for data", "text": "Fixture source"}]}}}
        if phase == "refine":
            assert intent == "REFINE_DASHBOARD_REVIEW"
            return {**root, "outcome": "PREPARED", "command": {"schemaId": intent + ":command:2",
                    "schemaVersion": "2", "payload": {"protocol": "dashboard-operations-v1", "operations": [
                        {"id": "name", "op": "rename_dashboard", "name": self.created_name + " refined"}]}}}
        if phase == "widget_edit":
            assert intent == "UPDATE_DASHBOARD_DRAFT"
            base = next(x["data"] for x in current["loadResults"] if x["loaderId"] == "review.base")
            inventory = base["actions"][0]["currentWidgetInventory"]["widgets"]
            speed, = [widget["key"] for widget in inventory if widget["role"] == "CURRENT"]
            note, = [widget["id"] for widget in base["actions"][0]["parameters"]["definition"]["widgets"]
                     if widget["type"] == "context-note"]
            workflow = next(x["data"]["context"] for x in current["loadResults"] if x["loaderId"] == "workflow.context")
            data = next(x for x in workflow["dashboardDataChoices"] if x.get("key") == "speedKmh"
                        and any(view["widgetType"] == "time-series" for view in
                                x.get("views", workflow.get("dashboardViewSets", {}).get(x.get("viewsRef"), []))))
            return {**root, "outcome": "PREPARED", "command": {"schemaId": intent + ":command:2",
                    "schemaVersion": "2", "payload": {"protocol": "dashboard-operations-v1", "operations": [
                        {"id": "history", "op": "show_history", "dataRef": data["dataRef"],
                         "widgetKey": None, "view": None, "period": None},
                        {"id": "move", "op": "place_widgets", "targets": ["@history"], "position": "TOP", "anchor": None},
                        {"id": "size", "op": "resize_widgets", "targets": [speed], "width": "FULL", "height": 2,
                         "heightPercent": None},
                        {"id": "settings", "op": "set_presentation", "targets": [speed],
                         "settings": [{"key": "showTitle", "value": False}]},
                        {"id": "remove", "op": "remove_widgets", "targets": [note]}]}}}
        if phase == "undo":
            assert intent == "UPDATE_DASHBOARD_DRAFT"
            return {**root, "outcome": "PREPARED", "command": {"schemaId": intent + ":command:2",
                    "schemaVersion": "2", "payload": {"protocol": "dashboard-operations-v1",
                    "operations": [{"id": "undo", "op": "restore_review", "restoreSteps": 1}]}}}
        operations = [{"id": "name", "op": "rename_dashboard",
                       "name": self.created_name if phase in ("create", "typed_create", "pair") else self.edited_name}]
        payload = {"protocol": "dashboard-operations-v1", "operations": operations}
        if phase in ("create", "typed_create", "pair"):
            assert intent == "CREATE_DASHBOARD"
            if phase == "typed_create":
                assert current["contract"]["resolvedInputs"]["name"] == self.created_name
            workflow = next(x["data"]["context"] for x in reversed(current["loadResults"]) if x["loaderId"] == "workflow.context")
            speed = next(x for x in workflow["dashboardDataChoices"] if x.get("key") == "speedKmh")
            operations.extend([{"id": "speed", "op": "show_current", "dataRef": speed["dataRef"]},
                               {"id": "note", "op": "add_note", "title": "Synthetic fixture", "text": "Recorded test observations"}])
            if phase == "pair":
                other = next(x for x in workflow["dashboardDataChoices"]
                             if x.get("key") == "speedKmh" and x["deviceRef"] != speed["deviceRef"])
                operations.append({"id": "otherSpeed", "op": "show_current", "dataRef": other["dataRef"]})
            payload["dashboardPeriod"] = "LAST_1_HOUR"
        else:
            assert phase == "edit" and intent == "UPDATE_DASHBOARD_DRAFT"
        return {**root, "outcome": "PREPARED", "command": {"schemaId": intent + ":command:2",
                "schemaVersion": "2", "payload": payload}}


class Handler(BaseHTTPRequestHandler):
    def log_message(self, *_):
        pass

    def do_POST(self):
        try:
            if self.headers.get("Transfer-Encoding", "").lower() == "chunked":
                parts = []
                while True:
                    size = int(self.rfile.readline().split(b";", 1)[0], 16)
                    if not size:
                        self.rfile.readline()
                        break
                    parts.append(self.rfile.read(size))
                    self.rfile.read(2)
                body = b"".join(parts)
            else:
                body = self.rfile.read(int(self.headers.get("Content-Length", "0")))
            if len(body) > 1_000_000:
                raise AssertionError("Fixture request too large")
            candidate = self.server.proposal(json.loads(body))
            response = {"id": "langgraph-fixture", "object": "chat.completion", "created": 1,
                        "model": "langgraph-workflow-fixture", "choices": [{"index": 0,
                            "message": {"role": "assistant", "content": json.dumps(candidate, ensure_ascii=False)}, "finish_reason": "stop"}],
                        "usage": {"prompt_tokens": 10, "completion_tokens": 10, "total_tokens": 20}}
            data = json.dumps(response).encode()
            self.send_response(200)
            self.send_header("Content-Type", "application/json")
            self.send_header("Content-Length", str(len(data)))
            self.end_headers()
            self.wfile.write(data)
        except Exception as error:
            frames = traceback.extract_tb(error.__traceback__)
            self.server.errors.append({"type": type(error).__name__, "phase": self.server.last_phase,
                                       "line": frames[-1].lineno if frames else None})
            self.send_error(500, "DETERMINISTIC_FIXTURE_CONTRACT_FAILURE")


