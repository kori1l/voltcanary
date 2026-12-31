import assert from "node:assert/strict";
import { execFileSync } from "node:child_process";
import fs from "node:fs";
import path from "node:path";
import { fileURLToPath } from "node:url";
import test from "node:test";

const root = fileURLToPath(new URL("..", import.meta.url));
const observability = path.join(root, "deploy/docker-compose/observability");
const rules = fs.readFileSync(path.join(observability, "alerts.yml"), "utf8");
/** Published by Prometheus and by Spring Boot, not by our code. */
const FRAMEWORK_METRICS = new Set(["up", "http_server_requests_seconds_count"]);
const FUNCTIONS = new Set(["sum", "by", "rate", "or"]);

function applicationMetrics() {
  const sources = execFileSync("git", ["grep", "-hoE", '"[a-z]+(\\.[a-z_]+)+"', "--", "backend/services/*/src/main/java/*"], {
    cwd: root,
    encoding: "utf8",
    maxBuffer: 32 * 1024 * 1024,
  });
  return new Set(sources.split("\n").map((name) => name.replaceAll('"', "").replaceAll(".", "_")));
}

test("every alert reads a metric that the services publish", () => {
  const known = applicationMetrics();
  const expressions = [...rules.matchAll(/^\s+expr: (.*)$/gm)].map((match) => match[1]);
  assert.ok(expressions.length > 0);
  for (const expression of expressions) {
    const names = expression
      .replace(/\{[^}]*\}|\[[^\]]*\]|by \([^)]*\)/g, "")
      .match(/[a-z][a-z_]+/g)
      .filter((name) => !FUNCTIONS.has(name));
    for (const name of names)
      assert.ok(
        FRAMEWORK_METRICS.has(name) || known.has(name.replace(/_total$/, "")),
        `unknown metric ${name}`,
      );
  }
});

test("Prometheus loads the rules and Compose mounts them", () => {
  assert.match(fs.readFileSync(path.join(observability, "prometheus.yml"), "utf8"), /alerts\.yml/);
  assert.match(
    fs.readFileSync(path.join(root, "docker-compose.yml"), "utf8"),
    /observability\/alerts\.yml:\/etc\/prometheus\/alerts\.yml:ro/,
  );
});
