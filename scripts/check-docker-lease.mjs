import { readdirSync, readFileSync } from "node:fs";
import { join, relative, sep } from "node:path";
import { fileURLToPath } from "node:url";

const root = fileURLToPath(new URL(".", import.meta.url));
// Internal adapters run synchronously under their owning entrypoint.
const adapters = new Map([
  ["ai_chat_verification/collect.py", "ai_chat_verification/__main__.py"],
  ["ai_dashboard_eval/state_smoke.py", "ai-dashboard-task-state-smoke.py"],
  ["ai_dashboard_eval/source_choice_smoke.py", "ai-dashboard-source-choice-smoke.py"],
  ["load-tests/CapacityHarness.psm1", "load-tests/run.ps1"],
  ["docker_candidate.py", "docker_lease.py"],
]);
const docker =
  /\bdocker(?:\.exe)?\s+(?:@|compose\b|run\b|start\b|exec\b|restart\b|stop\b|build\b|rm\b|system\b)|["']docker["']\s*,/i;
const guarded = /with lease\(|with docker_lease\.lease\(|Enter-VoltCanaryLease\b/;
const source = (path) => readFileSync(join(root, path), "utf8");
for (const entry of readdirSync(root, { recursive: true, withFileTypes: true })) {
  if (!entry.isFile() || !/\.(?:py|ps1|psm1|m?js|sh)$/.test(entry.name)) continue;
  const path = relative(root, join(entry.parentPath, entry.name)).split(sep).join("/");
  if (["check-docker-lease.mjs", "test_docker_lease.py"].includes(path)) continue;
  if (!/-smoke\.(?:py|ps1)$/.test(path) && !docker.test(source(path))) continue;
  if (!guarded.test(source(adapters.get(path) ?? path))) {
    console.error("Missing Docker lease", path);
    process.exitCode = 1;
  }
}
