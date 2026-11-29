import assert from "node:assert/strict";
import test from "node:test";
import java from "prettier-plugin-java";
import { javaViolations } from "./lib/java-boundaries.mjs";

const plan = "backend/services/example/src/main/java/example/orchestration/plan/Policy.java";

async function violations(filename, source) {
  return javaViolations(filename, await java.parsers.java.parse(source));
}

test("plan policies cannot import persistence adapters", async () => {
  const result = await violations(
    plan,
    `
    package example.orchestration.plan;
    import com.voltcanary.aiagent.adapter.JdbcIntentPlanStore;
    public class Policy {}
  `,
  );
  assert.match(result.join("\n"), /plan policy depends on infrastructure/);
});

test("qualified infrastructure references cannot bypass the plan boundary", async () => {
  const result = await violations(
    plan,
    `
    package example.orchestration.plan;
    public class Policy { org.springframework.jdbc.core.JdbcTemplate jdbc; }
  `,
  );
  assert.match(result.join("\n"), /plan policy depends on infrastructure/);
});

test("plan policies can depend on the orchestration contracts", async () => {
  const result = await violations(
    plan,
    `
    package example.orchestration.plan;
    import com.voltcanary.aiagent.orchestration.collaboration.Requirements;
    public class Policy {}
  `,
  );
  assert.deepEqual(result, []);
});

test("qualified SQL types are infrastructure even without an import", async () => {
  const result = await violations(
    plan,
    `
    package example.orchestration.plan;
    public class Policy { javax.sql.DataSource dataSource; }
  `,
  );
  assert.match(result.join("\n"), /plan policy depends on infrastructure/);
});

test("controllers still cannot import repositories", async () => {
  const result = await violations(
    "backend/example/controller/Example.java",
    `
    package example.controller;
    import com.voltcanary.device.repository.DeviceRepository;
    public class Example {}
  `,
  );
  assert.match(result.join("\n"), /controller accesses infrastructure directly/);
});

test("application ports cannot hide SQL or concrete persistence", async () => {
  const file = "backend/services/device-service/src/main/java/com/voltcanary/device/variable/application/Policy.java";
  const result = await violations(file, `package example; public class Policy { org.springframework.jdbc.core.JdbcTemplate db; }`);
  assert.match(result.join("\n"), /application depends on persistence/);
});
test("dashboard ports use independent contracts", async () => {
  const file = "backend/services/dashboard-service/src/main/java/com/voltcanary/dashboard/port/Reads.java";
  const result = await violations(file, `package example; import com.voltcanary.dashboard.query.QueryTypes; public interface Reads {}`);
  assert.match(result.join("\n"), /dashboard port depends on query implementation/);
});
