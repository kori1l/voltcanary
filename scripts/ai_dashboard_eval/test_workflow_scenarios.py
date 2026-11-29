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
