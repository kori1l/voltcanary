"""Join local persisted turns and model exchanges to independent case observations."""

import json
import hashlib
import subprocess
from collections import defaultdict
from enum import Enum
from pathlib import Path
from uuid import UUID

from scripts.ai_dashboard_eval.call_accounting import RECOVERY, from_trace
from scripts.ai_chat_verification.retries import retry_diffs

DATABASE = "voltcanary_ai_agent"
POSTGRES_SERVICE = "postgres"
WIRE_REQUEST = "request"
WIRE_RESPONSE = "response"
WIRE_HTTP_STATUS = "http_status"
WIRE_VALIDATOR = "validator_input"
WIRE_REJECTION = "validation_rejection"


class ModelPhase(str, Enum):
    PLANNER = "PLANNER"
    STEP = "STEP"


class TraceStage(str, Enum):
    MODEL_CALL = "MODEL_CALL"
    TURN = "TURN"
    BUDGET = "BUDGET"


class CallStatus(str, Enum):
    SUCCEEDED = "SUCCEEDED"
    FAILED = "FAILED"
    STARTED = "STARTED"
    RESERVED = "RESERVED"


class CaptureStatus(str, Enum):
    COMPLETE = "COMPLETE"
    MISSING_REQUEST = "MISSING_REQUEST"
    MISSING_RESPONSE = "MISSING_RESPONSE"
    MISSING_BOTH = "MISSING_BOTH"
    NOT_DISPATCHED = "NOT_DISPATCHED"


class Intent(str, Enum):
    CREATE_DEVICE = "CREATE_DEVICE"
    CREATE_DATA_SOURCE = "CREATE_DATA_SOURCE"
    CREATE_DASHBOARD = "CREATE_DASHBOARD"


def retry_lane(call):
    phase = call.get("phase")
    step_id = call.get("stepId")
    if phase == ModelPhase.PLANNER or (phase == ModelPhase.STEP and step_id):
        return call.get("requestId"), phase, step_id
    return None


def fetch(request_ids, compose_files):
    ids = ",".join(f"'{UUID(request_id)}'::uuid" for request_id in request_ids)
    if not ids:
        raise ValueError("No submitted turns to collect")
    query = f"""
        SELECT json_build_object(
          'requests', COALESCE((
            SELECT json_agg(json_build_object(
              'requestId', r.request_id, 'conversationId', r.conversation_id,
              'planId', r.plan_id, 'canonical', r.request_json::jsonb, 'text', m.display_text, 'submittedAt', m.created_at))
            FROM ai_orchestration_requests r
            LEFT JOIN ai_conversation_messages m ON m.id = r.message_id
            WHERE r.request_id IN ({ids})), '[]'::json),
          'events', COALESCE((
            SELECT json_agg(json_build_object(
              'requestId', request_id, 'stage', stage, 'status', status, 'attemptId', attempt_id,
              'createdAt', created_at, 'sequence', sequence, 'planId', payload_json::jsonb->>'planId',
              'code', code, 'truncated', truncated, 'durationMs', duration_ms, 'details', payload_json::jsonb)
              ORDER BY request_id, sequence)
            FROM ai_assistant_trace_events WHERE request_id IN ({ids})), '[]'::json),
          'messages', COALESCE((
            SELECT json_agg(json_build_object('requestId', request_id, 'messageId', id,
              'conversationId', conversation_id, 'role', role, 'kind', kind, 'text', display_text)
              ORDER BY conversation_id, sequence)
            FROM ai_conversation_messages WHERE request_id IN ({ids})), '[]'::json),
          'ledger', COALESCE((
            SELECT json_agg(json_build_object('callId', call_id, 'requestId', turn_id, 'createdAt', created_at,
              'ledgerStatus', status, 'requestDigest', request_digest, 'planId', plan_id,
              'phase', attempt_json::jsonb->>'phase', 'purpose', attempt_json::jsonb->>'purpose',
              'usage', usage_json::jsonb))
            FROM ai_model_budget_attempts WHERE turn_id IN ({ids})), '[]'::json)
        )
    """
    command = ["docker", "compose"]
    for filename in compose_files:
        command.extend(("-f", str(filename)))
    command.extend(("exec", "-T", POSTGRES_SERVICE, "sh", "-c",
                    'psql -X -v ON_ERROR_STOP=1 -U "$POSTGRES_USER" -d "$1" -Atc "$2"',
                    "chat-verification", DATABASE, query))
    return json.loads(subprocess.run(command, check=True, capture_output=True).stdout)


def request_ids(index):
    result = [request_id for trial in index["trials"] for turn in trial["turns"]
              for request_id in [turn["requestId"], *turn.get("relatedRequestIds", [])]]
    if len(set(result)) != len(result):
        raise ValueError("A submission or related request is assigned to more than one turn")
    return result


def collect(index, wire_dir: Path, records):
    request_ids(index)
    requests = {item["requestId"]: item for item in records["requests"]}
    ledger = defaultdict(list)
    for item in records["ledger"]:
        ledger[item.get("requestId")].append(item)
    events = defaultdict(list)
    for item in records["events"]:
        events[item["requestId"]].append(item)
    messages = defaultdict(list)
    for item in records.get("messages", []):
        messages[item["requestId"]].append(item)
    for trial in index["trials"]:
        for turn in trial["turns"]:
            stored = requests.get(turn["requestId"])
            linked_ids = [turn["requestId"], *turn.get("relatedRequestIds", [])]
            linked = [requests[key] for key in linked_ids if key in requests]
            for record in linked:
                if turn["conversationId"] != record["conversationId"]:
                    raise ValueError("Persisted conversation differs from execution index")
                if stored and stored.get("planId") and record.get("planId") and stored["planId"] != record["planId"]:
                    raise ValueError("Related request belongs to a different persisted plan")
            selection = stored["canonical"].get("selection", []) if stored else []
            context = {}
            for item in selection:
                if item["field"] == "deviceId":
                    context.setdefault("deviceIds", []).append(item["ref"])
                else:
                    context[item["field"]] = item["ref"]
            if stored:
                turn["text"] = stored["text"]
                turn["submittedAt"] = stored.get("submittedAt")
                turn["uiContext"] = context
                turn["submissionReference"] = "ai_orchestration_requests/" + turn["requestId"]
            turn["unresolvedRequestIds"] = [key for key in linked_ids if key not in requests]
            turn["journalMessages"] = [message for key in linked_ids for message in messages[key]
                                       if message["conversationId"] == turn["conversationId"]]
            replies = [message["text"] for message in turn["journalMessages"]
                       if str(message.get("role", "")).lower() == "assistant" and message.get("text")]
            if replies:
                turn["assistantReply"] = "\n\n".join(replies)
            turn["trace"] = sorted((event for key in linked_ids for event in events[key]),
                                   key=lambda item: item.get("sequence", 0))
            terminal = next((item for item in reversed(turn["trace"])
                             if item["stage"] == TraceStage.TURN and item["status"] == CallStatus.FAILED
                             and item.get("code")), None)
            if terminal:
                turn.setdefault("terminalFailure", {"stage": "turn", "code": terminal["code"],
                                                    "reference": "ai_assistant_trace_events/" + terminal["attemptId"]})
            records_by_request = [collect_calls(key, events[key], ledger[key], wire_dir) for key in linked_ids]
            turn["accountingComplete"] = not turn["unresolvedRequestIds"] and all(row[0] for row in records_by_request)
            turn["calls"] = sorted((call for _, calls in records_by_request for call in calls),
                                   key=lambda call: (call.get("createdAt") or "", call["callId"]))
            turn["retryComparisons"] = retry_diffs(turn["calls"], retry_lane)
            add_wire_observations(turn)
    return index


def collect_calls(request_id, trace, ledger, wire_dir):
    accounting = from_trace(trace)
    traced = {item["callId"]: item for item in accounting["calls"]}
    booked = {item["callId"]: item for item in ledger}
    spans = defaultdict(list)
    for item in trace:
        if item["stage"] in (TraceStage.MODEL_CALL, TraceStage.BUDGET):
            identity = (item.get("details") or {}).get("callId") or item.get("attemptId")
            if identity:
                spans[identity].append(item)
    calls = []
    for identity in traced.keys() | booked.keys() | spans.keys():
        UUID(identity)  # Paths only use persisted UUIDs.
        row, booked_call = traced.get(identity, {}), booked.get(identity, {})
        span = spans[identity]
        execution = [item for item in span if item["stage"] == TraceStage.MODEL_CALL]
        details = {key: value for item in span for key, value in (item.get("details") or {}).items()}
        files = {
            f"{name}Reference": wire_dir / f"{identity}-{suffix}"
            for name, suffix in (("request", WIRE_REQUEST), ("response", WIRE_RESPONSE),
                                 ("httpStatus", WIRE_HTTP_STATUS),
                                 ("validator", WIRE_VALIDATOR), ("rejection", WIRE_REJECTION))
        }
        captures = {key: str(path.resolve()) for key, path in files.items() if path.is_file()}
        dispatch_denied = any(item.get("code") == "DISPATCH_ACCESS_DENIED" for item in span)
        status = capture_status(captures, dispatch_denied and not execution)
        calls.append(booked_call | row | captures | {
            "callId": identity, "requestId": request_id,
            "createdAt": next((item["createdAt"] for item in execution if item.get("createdAt")),
                              booked_call.get("createdAt")),
            "phase": row.get("phase") or details.get("phase") or booked_call.get("phase"),
            "purpose": row.get("purpose") or details.get("purpose") or booked_call.get("purpose"),
            "stepId": details.get("stepId"), "providerId": details.get("providerId"),
            "modelConfigId": row.get("modelConfigId") or details.get("modelConfigId"),
            "outputMode": row.get("outputMode") or details.get("outputMode"),
            "errorCode": row.get("code") or next((item["code"] for item in reversed(span) if item.get("code")), None),
            "validation": details.get("validation"), "captureStatus": status,
            "httpStatus": files["httpStatusReference"].read_text(encoding="utf-8").strip()
            if "httpStatusReference" in captures else None,
            "usage": booked_call.get("usage") or row.get("usage"),
            "repair": (row.get("purpose") or details.get("purpose") or booked_call.get("purpose")) in RECOVERY,
            "retryOfCallId": details.get("retryOfCallId"),
            "traceAvailable": bool(execution),
            "captureHashes": {key: hashlib.sha256(path.read_bytes()).hexdigest()
                              for key, path in files.items() if key in captures},
        })
    complete = accounting["complete"] and all(call["traceAvailable"] or
        call["captureStatus"] == CaptureStatus.NOT_DISPATCHED for call in calls)
    return complete, calls


def capture_status(captures, dispatch_denied):
    if "requestReference" in captures:
        return CaptureStatus.COMPLETE if "responseReference" in captures else CaptureStatus.MISSING_RESPONSE
    if "responseReference" in captures:
        return CaptureStatus.MISSING_REQUEST
    return CaptureStatus.NOT_DISPATCHED if dispatch_denied else CaptureStatus.MISSING_BOTH


def add_wire_observations(turn):
    planners = [call for call in turn["calls"] if call["phase"] == ModelPhase.PLANNER
                and call.get("requestId") == turn["requestId"]]
    if not planners:
        return
    for stage, rows in planner_wire_observations(planners[-1]).items():
        turn.setdefault("observations", {}).setdefault(stage, []).extend(rows)
    turn["firstPlannerObservations"] = planner_wire_observations(planners[0])


def planner_wire_observations(call):
    observations = {}
    if not call.get("requestReference"):
        return observations
    request = json.loads(Path(call["requestReference"]).read_bytes())
    messages = request.get("messages") or []
    try:
        context = json.loads(messages[-1]["content"]) if messages else {}
    except (TypeError, ValueError):
        return observations
    devices = {fact["value"] for fact in context.get("facts", [])
               if fact.get("field") == "deviceId" and isinstance(fact.get("value"), str)}
    if len(devices) == 1:
        observations.setdefault("model_input", []).append({
            "reference": call["requestReference"], "value": {"deviceId": next(iter(devices))}
        })
    if not call.get("validatorReference"):
        return observations
    proposal = json.loads(Path(call["validatorReference"]).read_bytes())
    steps = proposal.get("steps") or []
    if not steps:
        return observations
    retained = {goal["goalId"] for goal in (context.get("planSummary") or {}).get("goals", [])}
    available = (retained - set(proposal.get("supersedesGoalIds") or [])) | {
        goal["goalId"] for goal in proposal.get("proposedGoals", [])
    }
    intents = [step.get("intentId") for step in steps]
    predecessors = {step["stepId"]: step.get("dependsOn") or [] for step in steps}

    remaining = {key: set(values) for key, values in predecessors.items()}
    while ready := {key for key, values in remaining.items() if not values}:
        remaining = {key: values - ready for key, values in remaining.items() if key not in ready}

    def ancestors(step_id):
        pending = list(predecessors[step_id])
        visited = {step_id}
        while pending:
            candidate = pending.pop()
            if candidate not in visited:
                visited.add(candidate)
                pending.extend(predecessors.get(candidate, []))
        return visited - {step_id}

    def ids_for(intent):
        return {step["stepId"] for step in steps if step.get("intentId") == intent}

    devices = ids_for(Intent.CREATE_DEVICE)
    sources = ids_for(Intent.CREATE_DATA_SOURCE)
    dashboards = ids_for(Intent.CREATE_DASHBOARD)
    dashboard_dependencies = ancestors(next(iter(dashboards))) if len(dashboards) == 1 else set()
    source_dependencies = ancestors(next(iter(sources))) if len(sources) == 1 else set()

    observations.setdefault("planner_validation", []).append({
        "reference": call["validatorReference"],
        "value": {"goalReferencesValid": all(
            bool(step.get("goalIds")) and set(step["goalIds"]) <= available for step in steps
        ), "intents": sorted(intents, key=str),
            "rootIntents": sorted((step.get("intentId") for step in steps if not predecessors[step["stepId"]]), key=str),
            "dependencyGraphValid": len(predecessors) == len(steps) and not remaining,
            "plannerAccepted": call["status"] == CallStatus.SUCCEEDED,
            "deviceBeforeSource": len(devices) == 1 and bool(devices & source_dependencies),
            "sourceBeforeDashboard": len(sources) == 1 and bool(sources & dashboard_dependencies),
            "dashboardDeviceDependencyCount": len(devices & dashboard_dependencies)
        }
    })
    return observations
