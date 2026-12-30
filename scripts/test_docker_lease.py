"""Local coordination tests. Never stop, build or start a Docker service."""
import json
import os
from pathlib import Path
import subprocess
import sys
import tempfile
import unittest
from unittest.mock import patch

import docker_candidate as candidate
import docker_lease as coordinator

WAIT_SECONDS = 15
CHILD = """
import sys
from pathlib import Path
import docker_lease as c
c.STATE = Path(sys.argv[1])
c.ROOT = c.STATE
c.git = lambda *args: ""
c.inspect_stack = lambda project: None
with c.lease("child"):
    print("ready", flush=True)
    sys.stdin.readline()
"""


class LeaseTests(unittest.TestCase):
    def setUp(self):
        temporary = tempfile.TemporaryDirectory()
        self.addCleanup(temporary.cleanup)
        self.state = Path(temporary.name)
        for mock in (patch.object(coordinator, "STATE", self.state),
                     patch.object(coordinator, "inspect_stack"),
                     patch.object(coordinator, "ROOT", self.state / "worktree"),
                     patch.object(coordinator, "git", return_value=""),
                     patch.dict(os.environ, {coordinator.WAIT_ENV: "0"})):
            mock.start()
            self.addCleanup(mock.stop)

    def test_timeout_then_crash_releases(self):
        with subprocess.Popen([sys.executable, "-c", CHILD, str(self.state)],
                              cwd=Path(__file__).parent, stdin=subprocess.PIPE,
                              stdout=subprocess.PIPE, text=True) as child:
            try:
                self.assertEqual(child.stdout.readline().strip(), "ready")
                with self.assertRaises(TimeoutError), coordinator.lease("blocked"):
                    self.fail()
            finally:
                child.kill()
                child.wait(timeout=WAIT_SECONDS)
        with coordinator.lease("after crash"):
            self.assertEqual(coordinator.owner()["purpose"], "after crash")

    def test_nested_then_exception(self):
        with self.assertRaisesRegex(ValueError, "deliberate"):
            with coordinator.lease("outer") as outer, coordinator.lease("inner") as inner:
                self.assertEqual(outer, inner)
                with self.assertRaises(RuntimeError), coordinator.lease("nested", candidate=True):
                    self.fail()
                raise ValueError("deliberate")
        self.assertFalse(coordinator.owner())
        self.assertNotIn("token", (self.state / "history.jsonl").read_text())

    def test_foreign_mount(self):
        coordinator.check_directory([str(coordinator.ROOT)])
        with self.assertRaises(RuntimeError):
            coordinator.check_directory([str(self.state)])

    def test_candidate_failure_restores_exact_previous_ids(self):
        record = dict(project="vc-test", dirty=False)
        prior = ["first", "second"]
        def execute(argv, **kwargs):
            if "up" in argv:
                raise RuntimeError("startup")
        with patch.object(candidate, "running", return_value=prior), \
                patch.object(candidate.subprocess, "run", side_effect=execute) as run, \
                patch.dict(os.environ, {"VC_RUN_DIR": str(self.state)}):
            with self.assertRaisesRegex(RuntimeError, "exclusive"):
                candidate.run_candidate(record, [], False)
            with self.assertRaisesRegex(RuntimeError, "startup"):
                candidate.run_candidate(record, [], True)
            commands = [call.args[0] for call in run.call_args_list]
            self.assertEqual(commands[-4], ["docker", "stop", *prior])
            self.assertIn("vc-test", commands[-3])
            self.assertEqual(commands[-2][-1], "down")
            self.assertEqual(commands[-1], ["docker", "start", *prior])
            self.assertEqual(json.loads((self.state / "resume.json").read_text())["prior"], prior)


if __name__ == "__main__":
    unittest.main()
