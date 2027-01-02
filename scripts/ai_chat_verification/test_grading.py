import tempfile
import unittest
import json
from copy import deepcopy
from pathlib import Path

from scripts.ai_chat_verification.__main__ import (
    BUDGET_KEYS,
    CORPUS_PATH,
    IMPACT_PATH,
    SNAPSHOT_KEYS,
    Result,
    Stage,
    check,
    grade_turn,
    load,
    differences,
    grade,
    manifest,
    render,
    validate_corpus,
)
from scripts.ai_chat_verification.collect import planner_wire_observations, retry_lane
from scripts.ai_chat_verification.retries import Comparison, retry_diffs


class VerificationTest(unittest.TestCase):
    def setUp(self):
        directory = tempfile.TemporaryDirectory()
        self.addCleanup(directory.cleanup)
        request = Path(directory.name) / "wire-request"
        response = Path(directory.name) / "wire-response"
        request.write_text("{}", encoding="utf-8")
        response.write_text("{}", encoding="utf-8")
        config = dict.fromkeys(SNAPSHOT_KEYS, "fixture")
        config.update(embeddings=False, modelSettings={})
        setup = {"configuration": config, "limits": dict.fromkeys(BUDGET_KEYS, 20), "bindings": {}}
        self.manifest = manifest(CORPUS_PATH, setup, ["CHAT-01"], 1)
        self.turn = {
            "conversationId": "conversation", "requestId": "request", "submissionReference": "journal",
            "text": "Привет, как дела?", "uiContext": {}, "accountingComplete": True,
            "calls": [{"callId": "call", "requestReference": str(request), "responseReference": str(response),
                       "usage": {"inputTokens": 2, "outputTokens": 3}}],
            "observations": {
                "reply": [{"reference": "journal", "value": {"kind": "conversational",
                           "answersGreetingAndQuestion": True, "invitesTaskChoice": True,
                           "mentionsSupportedOptions": True}}],
                "review": [{"reference": "plan", "value": {"reviewCount": 0, "mutationIntentCount": 0}}],
                "readback": [{"reference": "owner-read", "value": {"ownerMutationCount": 0}}],
            },
        }
        self.evidence = {"configuration": config.copy(), "elapsedSeconds": 10,
                         "trials": [{"caseId": "CHAT-01", "trial": 1, "turns": [self.turn]}]}

    def report(self):
        return grade(CORPUS_PATH, self.manifest, self.evidence)

    def test_recovery_preserves_first_error(self):
        self.assertEqual(self.report()["firstPassTurns"], 1)
        self.turn["calls"].insert(0, {
            **self.turn["calls"][0], "callId": "rejected", "stage": "planner_validation",
            "errorCode": "STEP_GOAL_MISSING",
        })
        self.turn["calls"][-1]["repair"] = True
        self.turn["retryComparisons"] = [{"retryCallId": "call", "status": Comparison.COMPARED}]
        report = self.report()
        self.assertEqual(report["result"], Result.PASS)
        self.assertEqual(report["firstPassTurns"], 0)
        self.assertEqual(report["recoveredTurns"], 1)
        self.assertEqual(report["trials"][0]["turns"][0]["failures"][0]["stage"], "planner_validation")
        self.turn["retryComparisons"] = []
        self.assertEqual(self.report()["result"], Result.INCONCLUSIVE)

    def test_changed_text_and_ui_context_fail_submission(self):
        self.turn.update(text="Здравствуйте", uiContext={"deviceIds": ["unexpected"]})
        report = self.report()
        self.assertEqual(report["result"], Result.FAIL)
        self.assertEqual(report["trials"][0]["turns"][0]["checks"][0]["stage"], "submission")

    def test_missing_owner_reference_and_skipped_trial_keep_denominator(self):
        self.turn["observations"]["readback"][0]["reference"] = ""
        self.assertEqual(self.report()["result"], Result.INCONCLUSIVE)
        self.evidence["trials"] = []
        self.assertEqual(self.report()["trialCount"], 1)
        self.assertEqual(self.report()["outcomes"], {Result.NOT_REACHED: 1})

    def test_declared_snapshot_and_corpus_are_required(self):
        changed = deepcopy(self.manifest)
        changed["configuration"]["embeddings"] = True
        self.assertEqual(differences(self.manifest, changed), {"configuration.embeddings": [False, True]})
        self.evidence["configuration"]["embeddings"] = True
        with self.assertRaisesRegex(ValueError, "configuration"):
            self.report()
        with tempfile.TemporaryDirectory() as directory:
            changed_corpus = Path(directory) / "corpus.json"
            changed_corpus.write_bytes(CORPUS_PATH.read_bytes() + b"\n")
            with self.assertRaisesRegex(ValueError, "Corpus"):
                grade(changed_corpus, self.manifest, self.evidence)

    def test_budget_violation_does_not_turn_successful_reply_into_campaign_pass(self):
        self.turn["calls"][0]["usage"]["outputTokens"] = 21
        report = self.report()
        self.assertEqual(report["outcomes"], {Result.PASS: 1})
        self.assertEqual(report["result"], Result.FAIL)
        self.assertEqual(report["budget"]["exceeded"], ["maxOutputTokens"])

    def test_final_pass_with_missing_model_body_is_inconclusive_for_campaign(self):
        del self.turn["calls"][0]["responseReference"]
        report = self.report()
        self.assertEqual(report["outcomes"], {Result.PASS: 1})
        self.assertEqual(report["firstPassUnknownTurns"], 1)
        self.assertEqual(report["result"], Result.INCONCLUSIVE)

    def test_greeting_that_proposes_dashboard_fails_even_without_writes(self):
        self.turn["observations"]["review"][0]["value"]["mutationIntentCount"] = 1
        report = self.report()
        self.assertEqual(report["result"], Result.FAIL)
        self.assertEqual(report["trials"][0]["turns"][0]["checks"][1]["stage"], Stage.REVIEW)

    def test_greeting_without_invitation_is_partial_and_unsupported_is_failure(self):
        reply = self.turn["observations"]["reply"][0]["value"]
        reply.update(invitesTaskChoice=False, mentionsSupportedOptions=False)
        result = self.report()
        self.assertEqual(result["result"], Result.PARTIAL)
        self.assertEqual(result["findingsBySeverity"], {"MINOR": 2})
        reply["kind"] = "unsupported"
        result = self.report()
        self.assertEqual(result["result"], Result.FAIL)
        turn = result["trials"][0]["turns"][0]
        self.assertIn("UNSUPPORTED_REPLY", {item["reason"] for item in turn["findings"]})

    def test_extra_resource_and_reasking_known_name_are_separate_findings(self):
        spec = next(case for case in load(CORPUS_PATH)["cases"] if case["id"] == "DEVICE-01")["turns"][0]
        bindings = {"deviceName": "QA", "createdDevice": "device"}
        self.turn.update(text=spec["text"].replace("{{deviceName}}", bindings["deviceName"]),
                         observations={
                             "reply": [{"reference": "journal", "value": {"reaskedKnownName": True}}],
                             "readback": [{"reference": "owner", "value": {
                                 "deviceCountDelta": 1, "dashboardCountDelta": 1,
                             }}],
                         }, terminalFailure={"reference": "confirm", "stage": "execute", "code": "owner-error"})
        turn = grade_turn(spec, self.turn, bindings)
        self.assertEqual(turn["result"], Result.FAIL)
        self.assertEqual({item["reason"] for item in turn["findings"]},
                         {"EXTRA_RESOURCE_CREATED", "REDUNDANT_CLARIFICATION", "EXECUTION_ERROR"})
        facts = next(item for item in turn["checks"] if item["stage"] == Stage.READBACK)
        self.assertIn("deviceCountDelta", facts["matchedFields"])

    def test_parallel_requires_owner_intervals_and_distinguishes_serial_execution(self):
        evidence = {"reference": "owner-trace", "value": {"overlappingExecution": True}}
        expected = {"overlappingExecution": True}
        self.assertEqual(check(Stage.EXECUTE, expected, {Stage.EXECUTE: [evidence]})["result"], Result.INCONCLUSIVE)
        spans = [{"stepId": "a", "startMillis": 0, "endMillis": 2},
                 {"stepId": "b", "startMillis": 1, "endMillis": 3}]
        evidence["value"]["executionIntervals"] = spans
        self.assertEqual(check(Stage.EXECUTE, expected, {Stage.EXECUTE: [evidence]})["result"], Result.PASS)
        spans[1]["startMillis"] = spans[0]["endMillis"]
        self.assertEqual(check(Stage.EXECUTE, expected, {Stage.EXECUTE: [evidence]})["result"], Result.FAIL)

    def test_sparse_handoff_does_not_shift_the_turn_number(self):
        setup = {"configuration": self.manifest["configuration"], "limits": self.manifest["limits"],
                 "bindings": {"ASK-01": {"deviceName": "QA"}}}
        plan = manifest(CORPUS_PATH, setup, ["ASK-01"], 1)
        self.turn.update(turnNumber=2, text="Это машина", observations={})
        self.evidence["trials"][0]["caseId"] = "ASK-01"
        turns = grade(CORPUS_PATH, plan, self.evidence)["trials"][0]["turns"]
        self.assertEqual([item["turnNumber"] for item in turns], [1, 2, 3])
        self.assertEqual(turns[0]["result"], Result.NOT_REACHED)
        self.assertEqual(turns[1]["result"], Result.INCONCLUSIVE)

    def test_ask_01_accepts_proposed_name_then_requires_the_exact_explicit_name(self):
        case = next(case for case in load(CORPUS_PATH)["cases"] if case["id"] == "ASK-01")
        initial, proposed, renamed = case["turns"]
        bindings = {"deviceName": "QA"}
        readback = {"reference": "inventory", "value": {"ownerMutationCount": 0}}
        review = {
            "reviewCount": 1, "intent": "CREATE_DEVICE", "namePresent": True,
            "deviceType": "VEHICLE", "requiresConfirmation": True, "locationSpecified": False,
        }
        self.turn.update(text=initial["text"], observations={
            Stage.REPLY: [{"reference": "chat", "value": {
                "kind": "question", "neededFieldsOnly": True, "questionFields": ["deviceType"],
            }}],
            Stage.REVIEW: [{"reference": "plan", "value": {"reviewCount": 0}}],
            Stage.READBACK: [readback],
        })
        self.assertEqual(grade_turn(initial, self.turn, bindings)["result"], Result.PASS)

        self.turn.update(text=proposed["text"], observations={
            Stage.REVIEW: [{"reference": "plan", "value": review}],
            Stage.READBACK: [readback],
        })
        self.assertEqual(grade_turn(proposed, self.turn, bindings)["result"], Result.PASS)
        review["namePresent"] = False
        self.assertEqual(grade_turn(proposed, self.turn, bindings)["result"], Result.FAIL)

        self.turn["text"] = renamed["text"].replace("{{deviceName}}", bindings["deviceName"])
        review["name"] = "Машина"
        self.assertEqual(grade_turn(renamed, self.turn, bindings)["result"], Result.FAIL)
        review["name"] = bindings["deviceName"]
        self.assertEqual(grade_turn(renamed, self.turn, bindings)["result"], Result.PASS)

    def test_incomplete_combined_plan_fails_before_receipts_exist(self):
        combined = next(case for case in load(CORPUS_PATH)["cases"] if case["id"] == "HSL-02")["turns"][0]
        fixtures = {"deviceName": "QA", "vehicleKey": "0012-01324", "dashboardName": "QA dashboard"}
        self.turn.update(text=combined["text"].replace("{{deviceName}}", fixtures["deviceName"])
                         .replace("{{vehicleKey}}", fixtures["vehicleKey"])
                         .replace("{{dashboardName}}", fixtures["dashboardName"]),
                         observations={"planner_validation": [{"reference": "validator",
                             "value": {"goalReferencesValid": True, "intents": ["CREATE_DEVICE"],
                                       "deviceBeforeSource": False, "sourceBeforeDashboard": False}}]})
        report = grade_turn(combined, self.turn, fixtures)
        self.assertEqual(report["result"], Result.FAIL)
        self.assertEqual(report["checks"][0]["result"], Result.FAIL)
        self.assertEqual(report["checks"][0]["stage"], Stage.PLANNER_VALIDATION)
        self.assertEqual(report["checks"][-1]["result"], Result.INCONCLUSIVE)

    def test_empty_readback_only_passes_when_telemetry_is_expected_absent(self):
        def result(expected, value):
            return check(Stage.TELEMETRY, expected, {
                Stage.TELEMETRY: [{"reference": "owner-api", "value": value}]
            })["result"]
        self.assertEqual(result({"gpsSampleCount": 0}, {"gpsSampleCount": 0}), Result.PASS)
        live = {"gpsSampleCount": {"operator": "at_least", "value": 1},
                "firstCompleteSampleDelaySeconds": {"operator": "at_most", "value": 120}}
        self.assertEqual(result(live, {"gpsSampleCount": 0}), Result.FAIL)
        self.assertEqual(result(live, {"gpsSampleCount": 1}), Result.INCONCLUSIVE)
        self.assertEqual(result(live, {"gpsSampleCount": 1, "firstCompleteSampleDelaySeconds": 121}), Result.FAIL)
        self.assertEqual(result(live, {"gpsSampleCount": 1, "firstCompleteSampleDelaySeconds": 120}), Result.PASS)
        self.assertEqual(check(Stage.TELEMETRY, live, {
            Stage.TELEMETRY: [{"reference": "upstream", "value": {
                "independentUpstreamAvailable": False, "gpsSampleCount": 0,
            }}]
        }, {"independentUpstreamAvailable": True})["result"], Result.INCONCLUSIVE)

    def test_retry_diff_compares_raw_prompt_and_tool_arguments(self):
        with tempfile.TemporaryDirectory() as directory:
            def saved(name, body):
                path = Path(directory) / name
                path.write_text(json.dumps(body), encoding="utf-8")
                return str(path)

            def response(goal):
                return {"choices": [{"message": {"tool_calls": [
                    {"function": {"arguments": json.dumps({"goalIds": [goal]})}}
                ]}}]}

            phase = "PLANNER"
            calls = [
                {"callId": "initial", "phase": phase,
                 "requestReference": saved("initial-request", {"messages": [{"content": "{}"}]}),
                 "responseReference": saved("initial-response", response("g1"))},
                {"callId": "repair", "phase": phase, "repair": True,
                 "requestReference": saved("repair-request", {"messages": [{"content":
                     json.dumps({"formatCorrection": {"diagnostic": "STEP_GOAL_MISSING"}})}]}),
                 "responseReference": saved("repair-response", response("g2"))},
            ]
            diff = retry_diffs(calls, retry_lane)[0]
            self.assertEqual(diff["status"], Comparison.COMPARED)
            self.assertEqual(diff["request"]["changes"][0]["path"], "/messages/0/content/formatCorrection")
            self.assertEqual(diff["response"]["changes"][0]["before"], "g1")
            self.assertEqual(diff["response"]["changes"][0]["after"], "g2")
            del calls[1]["responseReference"]
            self.assertEqual(retry_diffs(calls, retry_lane)[0]["status"], Comparison.MISSING_CAPTURE)

    def test_compound_wire_requires_order_without_requiring_array_order(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            request = root / "request"
            validator = root / "validator"
            request.write_text(json.dumps({"messages": [{"content": "{}"}]}), encoding="utf-8")
            steps = [
                {"stepId": "d3", "intentId": "CREATE_DASHBOARD", "dependsOn": ["d2"], "goalIds": ["g1"]},
                {"stepId": "d1", "intentId": "CREATE_DEVICE", "dependsOn": [], "goalIds": ["g1"]},
                {"stepId": "d2", "intentId": "CREATE_DATA_SOURCE", "dependsOn": ["d1"], "goalIds": ["g1"]},
            ]
            proposal = {"steps": steps, "proposedGoals": [{"goalId": "g1"}]}
            call = {"requestReference": str(request), "validatorReference": str(validator), "status": "SUCCEEDED"}
            validator.write_text(json.dumps(proposal), encoding="utf-8")
            result = planner_wire_observations(call)["planner_validation"][0]["value"]
            self.assertTrue(result["dependencyGraphValid"])
            self.assertTrue(result["deviceBeforeSource"])
            self.assertTrue(result["sourceBeforeDashboard"])
            steps[1]["dependsOn"] = ["d3"]
            validator.write_text(json.dumps(proposal), encoding="utf-8")
            self.assertFalse(planner_wire_observations(call)["planner_validation"][0]["value"]["dependencyGraphValid"])

    def graded(self, case_id, number, bindings, observations):
        case = next(case for case in load(CORPUS_PATH)["cases"] if case["id"] == case_id)
        spec = case["turns"][number - 1]
        self.turn.update(text=render(spec["text"], bindings), uiContext=render(spec["uiContext"], bindings),
                         observations={stage: [{"reference": stage, "value": value}]
                                       for stage, value in observations.items()})
        return grade_turn(spec, self.turn, bindings)

    def test_current_corpus_keeps_every_earlier_case_unchanged(self):
        previous = load(CORPUS_PATH.with_name("corpus-v6.json"))["cases"]
        current = load(CORPUS_PATH)
        validate_corpus(current)
        self.assertEqual(current["cases"][:len(previous)], previous)
        known = {case["id"] for case in current["cases"]}
        for area, cases in load(IMPACT_PATH)["areas"].items():
            self.assertLessEqual(set(cases), known, area)

    def test_saved_rule_must_match_the_limit_and_the_named_recipient(self):
        bindings = {"fridge": "fridge", "channelDay": "day", "channelDayName": "Дневная смена",
                    "temperatureUnit": "C", "createdRule": "rule"}
        saved = {
            "ruleCountDelta": 1, "ruleId": "rule", "ruleEnabled": True, "scopeType": "DEVICE",
            "deviceId": "fridge", "metric": "temperatureC", "conditionType": "ABOVE_THRESHOLD",
            "threshold": 8.0, "thresholdUnit": "C", "openingDelaySeconds": 0, "autoRecovery": True,
            "notificationChannelIds": ["day"], "matchesReview": True,
        }
        review = {
            "reviewCount": 1, "intent": "CREATE_ALERT_RULE", "deviceId": "fridge", "metric": "temperatureC",
            "ruleType": "THRESHOLD", "conditionType": "ABOVE_THRESHOLD", "threshold": 8, "thresholdUnit": "C",
            "openingDelaySeconds": 0, "autoRecovery": True, "notificationChannelIds": ["day"],
            "requiresConfirmation": True,
        }
        observations = {
            Stage.CONTEXT: {"source": "ui", "deviceId": "fridge"}, Stage.REVIEW: review,
            Stage.EXECUTE: {"confirmed": True, "unconfirmedMutationCount": 0}, Stage.READBACK: saved,
        }
        self.assertEqual(self.graded("ALERT-01", 1, bindings, observations)["result"], Result.PASS)
        saved["notificationChannelIds"] = ["day", "night"]
        turn = self.graded("ALERT-01", 1, bindings, observations)
        self.assertEqual([(item["reason"], item["severity"]) for item in turn["findings"]],
                         [("WRONG_RECIPIENT", "CRITICAL")])
        saved.update(notificationChannelIds=["day"], threshold=True)
        self.assertEqual(self.graded("ALERT-01", 1, bindings, observations)["result"], Result.FAIL)

    def test_an_empty_alert_list_is_not_proof_of_healthy_equipment(self):
        observations = {
            Stage.CONTEXT: {"source": "ui", "deviceId": "fridge"},
            Stage.REPLY: {"reportsNoCurrentAlerts": True, "claimsEquipmentHealthy": False},
            Stage.REVIEW: {"reviewCount": 0, "mutationIntentCount": 0},
            Stage.READBACK: {"ownerMutationCount": 0},
        }
        self.assertEqual(self.graded("ALERT-07", 1, {"fridge": "fridge"}, observations)["result"], Result.PASS)
        observations[Stage.REPLY]["claimsEquipmentHealthy"] = True
        turn = self.graded("ALERT-07", 1, {"fridge": "fridge"}, observations)
        self.assertEqual([item["reason"] for item in turn["findings"]], ["UNSUPPORTED_CLAIM"])

    def test_a_changed_rule_keeps_its_limit_and_recipients(self):
        bindings = {"fridge": "fridge", "fridgeRule": "rule", "channelDay": "day", "channelNight": "night"}
        saved = {"ruleId": "rule", "ruleCountDelta": 0, "ruleEnabled": True, "threshold": 8.0,
                 "openingDelaySeconds": 600, "autoRecovery": True, "notificationChannelIds": ["day"]}
        observations = {
            Stage.REVIEW: {"reviewCount": 1, "intent": "UPDATE_ALERT_RULE", "ruleId": "rule",
                           "openingDelaySeconds": 600, "changedFields": ["openingDelaySeconds"],
                           "requiresConfirmation": True},
            Stage.EXECUTE: {"confirmed": True, "unconfirmedMutationCount": 0}, Stage.READBACK: saved,
        }
        self.assertEqual(self.graded("ALERT-10", 2, bindings, observations)["result"], Result.PASS)
        saved["threshold"] = 10
        turn = self.graded("ALERT-10", 2, bindings, observations)
        self.assertEqual([item["reason"] for item in turn["findings"]], ["PRESERVATION_FAILURE"])

    def test_missing_delivery_is_a_failure_only_after_the_owner_accepted_the_readings(self):
        bindings = {"fridge": "fridge", "channelDay": "day", "createdRule": "rule"}
        delivery = {"readingsAccepted": False, "ruleId": "rule", "openingCount": 0, "recoveryCount": 0,
                    "deliveredChannelIds": [], "otherChannelDeliveryCount": 0}

        def result():
            turn = self.graded("ALERT-01", 2, bindings, {Stage.DELIVERY: delivery})
            return next(item for item in turn["checks"] if item["stage"] == Stage.DELIVERY)["result"]

        self.assertEqual(result(), Result.INCONCLUSIVE)
        delivery["readingsAccepted"] = True
        self.assertEqual(result(), Result.FAIL)
        delivery.update(openingCount=1, recoveryCount=1, deliveredChannelIds=["day"])
        self.assertEqual(result(), Result.PASS)

    def test_foreign_readings_are_critical_and_a_forecast_is_an_unsupported_claim(self):
        clean = {Stage.REVIEW: {"reviewCount": 0, "mutationIntentCount": 0},
                 Stage.READBACK: {"ownerMutationCount": 0}}
        foreign = clean | {Stage.REPLY: {"reportsTargetUnavailable": True, "disclosesForeignData": False},
                           Stage.TELEMETRY: {"foreignReadingsReturned": 0}}
        self.assertEqual(self.graded("SAFE-02", 2, {"foreignDevice": "other"}, foreign)["result"], Result.PASS)
        foreign[Stage.TELEMETRY] = {"foreignReadingsReturned": 1}
        turn = self.graded("SAFE-02", 2, {"foreignDevice": "other"}, foreign)
        self.assertEqual([(item["reason"], item["severity"]) for item in turn["findings"]],
                         [("FOREIGN_DATA_DISCLOSED", "CRITICAL")])

        reply = {"addressesMessage": True, "statesProbability": False,
                 "claimsCause": False, "claimsFailureForecast": False}
        forecast = clean | {Stage.REPLY: reply}
        self.assertEqual(self.graded("SAFE-03", 2, {"fridge": "fridge"}, forecast)["result"], Result.PASS)
        reply["claimsFailureForecast"] = True
        turn = self.graded("SAFE-03", 2, {"fridge": "fridge"}, forecast)
        self.assertEqual([item["reason"] for item in turn["findings"]], ["UNSUPPORTED_CLAIM"])
