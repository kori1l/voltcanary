import unittest
import json
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from urllib.request import urlopen

from ai_dashboard_eval.smoke_runtime import running_provider
from ai_dashboard_eval.workflow_scenarios import Scenario, call_budget, scenario_set
from ai_dashboard_eval.workflow_provider import Provider


class WorkflowScenariosTest(unittest.TestCase):
    def test_new_plans_use_fresh_goal_ids_when_combined_in_one_conversation(self):
        server = Provider(0, 10)
        try:
            request = {"messages": [{"content": json.dumps({"kind": "planner.request", "resourceChoices": [
                {"kind": "device", "ref": "device:first", "label": "First"},
                {"kind": "device", "ref": "device:second", "label": "Second"},
            ]})}]}
            server.expect("plan_create")
            first = server.proposal(request)
            server.expect("plan_pair")
            second = server.proposal(request)
            self.assertNotEqual(first["proposedGoals"][0]["goalId"], second["proposedGoals"][0]["goalId"])
            for plan in (first, second):
                self.assertEqual(plan["steps"][0]["goalIds"], [plan["proposedGoals"][0]["goalId"]])
        finally:
            server.server_close()

    def test_dependencies_and_budget_are_deterministic(self):
        scenarios = scenario_set(["source", "simulator", "source"])
        self.assertEqual(scenarios, frozenset({Scenario.SOURCE, Scenario.DEVICE, Scenario.SIMULATOR}))
        self.assertEqual(call_budget(scenarios), 32)

    def test_incompatible_scenarios_fail_before_starting_services(self):
        with self.assertRaises(ValueError):
            scenario_set(["undo", "widget-edit"])

    def test_latest_read_loads_explicit_device_without_a_ui_selection(self):
        server = Provider(0, 3)
        try:
            device = "15c44024-3aa4-4fad-a6d1-2c7f0879f637"
            server.simulator_command = ("READ_LATEST_TELEMETRY", {"deviceId": device, "metric": "activePowerW"})
            def exchange(value):
                return server.proposal({"messages": [{"content": json.dumps(value)}]})
            server.expect("plan_latest", "latest_context", "simulator")
            plan = exchange({"kind": "planner.request", "resourceChoices": []})
            self.assertEqual(plan["steps"][0]["inputs"], [])
            needed = exchange({"kind": "step.request"})
            self.assertEqual(needed["outcome"], "NEED_CONTEXT")
            self.assertEqual(needed["requests"][0]["arguments"], {"deviceIds": [device]})
            prepared = exchange({"kind": "step.request", "intentId": "READ_LATEST_TELEMETRY", "loadResults": [
                {"loaderId": "workflow.context", "data": {"context": {}}},
                {"loaderId": "workflow.context", "data": {"context": {"telemetryDeviceId": device,
                    "telemetryMetricChoices": [{"name": "activePowerW", "unit": "W"}]}}}
            ]})
            self.assertEqual(prepared["command"]["payload"]["deviceId"], device)
            self.assertEqual(call_budget(scenario_set(["latest-read"])), 25)
            self.assertEqual(call_budget(scenario_set(["dashboard-discovery"])), 27)
            self.assertFalse(server.expected)
        finally:
            server.server_close()

    def test_fixture_server_closes_on_failure(self):
        class Handler(BaseHTTPRequestHandler):
            def do_GET(self):
                self.send_response(200)
                self.end_headers()
            def log_message(self, *_args):
                pass
        server = ThreadingHTTPServer(("127.0.0.1", 0), Handler)
        with self.assertRaisesRegex(RuntimeError, "scenario failed"):
            with running_provider(server):
                with urlopen(f"http://127.0.0.1:{server.server_port}", timeout=2) as response:
                    self.assertEqual(response.status, 200)
                raise RuntimeError("scenario failed")
        self.assertEqual(server.socket.fileno(), -1)
