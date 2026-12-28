import json
import tempfile
import unittest
from pathlib import Path
from uuid import uuid4

from scripts.ai_chat_verification.__main__ import CORPUS_PATH, IMPACT_PATH, focused_cases, load
from scripts.ai_chat_verification.collect import CaptureStatus, collect, collect_calls
from scripts.ai_chat_verification.report import markdown


def identity():
    return str(uuid4())


class EvidenceReportTest(unittest.TestCase):
    def test_related_request_and_ledger_only_attempt_are_both_visible(self):
        conversation, submit, confirm, traced, orphan = (identity() for _ in range(5))
        index = {"trials": [{"caseId": "DEVICE-01", "trial": 1, "turns": [
            {"conversationId": conversation, "requestId": submit, "relatedRequestIds": [confirm]}
        ]}]}
        requests = [{"requestId": key, "conversationId": conversation, "text": "Добавь автобус",
                     "canonical": {"selection": []}} for key in (submit, confirm)]
        trace = [
            {"requestId": submit, "attemptId": traced, "stage": "MODEL_CALL", "status": "STARTED",
             "details": {"phase": "PLANNER", "purpose": "PRIMARY"}},
            {"requestId": submit, "attemptId": traced, "stage": "MODEL_CALL", "status": "SUCCEEDED"},
        ]
        ledger = [{"requestId": confirm, "callId": orphan, "phase": "STEP", "ledgerStatus": "FAILED"}]
        with tempfile.TemporaryDirectory() as folder:
            directory = Path(folder)
            request = directory / f"{traced}-request"
            response = directory / f"{traced}-response"
            request.write_text(json.dumps({"model": "fixture", "messages": []}), encoding="utf-8")
            response.write_text(json.dumps({"model": "fixture", "choices": []}), encoding="utf-8")
            collected = collect(index, directory, {"requests": requests, "events": trace, "ledger": ledger})
            turn = collected["trials"][0]["turns"][0]
            calls = {call["callId"]:call for call in turn["calls"]}
            self.assertEqual(set(calls), {traced, orphan})
            self.assertEqual(calls[traced]["captureStatus"], CaptureStatus.COMPLETE)
            self.assertEqual(calls[orphan]["captureStatus"], CaptureStatus.MISSING_BOTH)
            self.assertFalse(turn["accountingComplete"])
            body = markdown(collected, directory)
            self.assertIn(f"[промпт]({request.name})", body)
            self.assertIn(f"[ответ]({response.name})", body)
            self.assertIn(orphan, body)
            self.assertIn(confirm, body)

    def test_budget_denial_is_not_reported_as_missing_provider_response(self):
        call_id, request_id = identity(), identity()
        _, rows = collect_calls(request_id, [
            {"attemptId": call_id, "stage": "BUDGET", "status": "FAILED",
             "code": "DISPATCH_ACCESS_DENIED"}
        ], [], Path("."))
        self.assertEqual(rows[0]["captureStatus"], CaptureStatus.NOT_DISPATCHED)

    def test_scope_selection_keeps_reproducer_and_neighbor_without_full_suite(self):
        selected = focused_cases(load(CORPUS_PATH), ["device"], ["HSL-01", "DEVICE-01"], load(IMPACT_PATH))
        self.assertEqual(selected, ["HSL-01", "DEVICE-01", "DEVICE-04", "CONF-01"])
