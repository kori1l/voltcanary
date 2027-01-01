import assert from "node:assert/strict";
import test from "node:test";
import java from "prettier-plugin-java";
import {
  LIMITS,
  Rule,
  compareWithBaseline,
  packageCycles,
  packageDependencies,
  qualityFindings,
} from "./lib/java-quality.mjs";

const area = (name) => `backend/services/example/src/main/java/com/voltcanary/example/${name}/Example.java`;

async function rules(directory, source) {
  const findings = qualityFindings(area(directory), source, await java.parsers.java.parse(source));
  return findings.map((finding) => finding.rule);
}

const type = (members, header = "") => `package example;\n${header}\npublic class Example {\n${members}\n}`;
const lines = (count) => Array.from({ length: count }, (_, i) => `int v${i} = 0;`).join("\n");
const parameters = (count) => Array.from({ length: count }, (_, i) => `Object p${i}`).join(", ");

const examples = [
  {
    rule: Rule.SERVICE_PERSISTENCE,
    directory: "service",
    rejected: type("", "import org.springframework.jdbc.core.JdbcTemplate;"),
    accepted: type("", "import com.voltcanary.example.repository.Rows;"),
  },
  {
    rule: Rule.SERVICE_PERSISTENCE,
    directory: "service",
    rejected: type("jakarta.persistence.EntityManager entities;"),
    accepted: type("", "import java.sql.Timestamp;"),
  },
  {
    rule: Rule.SERVICE_MESSAGING,
    directory: "service",
    rejected: type("", "import org.springframework.kafka.core.KafkaTemplate;"),
    accepted: type("", "import com.voltcanary.example.producer.Events;"),
  },
  {
    rule: Rule.SERVICE_HTTP,
    directory: "service",
    rejected: type("", "import org.springframework.web.server.ResponseStatusException;"),
    accepted: type("", "import com.voltcanary.common.business.failure.ApplicationFailure;"),
  },
  {
    rule: Rule.CONTROLLER_ADAPTER,
    directory: "controller",
    rejected: type("", "import com.voltcanary.example.adapter.JdbcRows;"),
    accepted: type("", "import com.voltcanary.example.port.Rows;"),
  },
  {
    rule: Rule.REPOSITORY_UPWARD,
    directory: "repository",
    rejected: type("", "import com.voltcanary.example.dto.RowResponse;"),
    accepted: type("", "import com.voltcanary.example.domain.Row;"),
  },
  {
    rule: Rule.INJECTION_ANNOTATION,
    directory: "service",
    rejected: type("@org.springframework.beans.factory.annotation.Autowired Object field;"),
    accepted: type("private final Object field; Example(Object field) { this.field = field; }"),
  },
  {
    rule: Rule.HAND_MADE_COLLABORATOR,
    directory: "service",
    rejected: type("Object mapper = new ObjectMapper();"),
    accepted: type("Object rows = new ArrayList<>();"),
  },
  {
    rule: Rule.HAND_MADE_COLLABORATOR,
    directory: "service",
    rejected: type("Object client = RestClient.create();"),
    accepted: type("Object client(RestClient.Builder builder) { return builder.build(); }"),
  },
  {
    rule: Rule.CLASS_SIZE,
    directory: "service",
    rejected: type(lines(LIMITS.classLines)),
    accepted: type(lines(LIMITS.classLines - 5)),
  },
  {
    rule: Rule.METHOD_SIZE,
    directory: "service",
    rejected: type(`void run() {\n${lines(LIMITS.methodLines)}\n}`),
    accepted: type(`void run() {\n${lines(LIMITS.methodLines - 2)}\n}`),
  },
  {
    rule: Rule.CONSTRUCTOR_SIZE,
    directory: "service",
    rejected: type(`Example() {}\nExample(${parameters(LIMITS.constructorDependencies + 1)}) {}`),
    accepted: type(`Example(${parameters(LIMITS.constructorDependencies)}) {}`),
  },
  {
    rule: Rule.CONSTRUCTOR_SIZE,
    directory: "service",
    rejected: `package example; @RequiredArgsConstructor class Example { ${"private final Object a; ".repeat(LIMITS.constructorDependencies + 1)} }`,
    accepted: `package example; @RequiredArgsConstructor class Example { ${"private static final Object A = 1; ".repeat(LIMITS.constructorDependencies + 1)} }`,
  },
  {
    rule: Rule.CASE_WITHOUT_LOCALE,
    directory: "service",
    rejected: type("String key(String name) { return name.toLowerCase(); }"),
    accepted: type("String key(String name) { return name.toLowerCase(Locale.ROOT); }"),
  },
  {
    rule: Rule.SYSTEM_CLOCK,
    directory: "service",
    rejected: type("Object time() { return Instant.now(); }"),
    accepted: type("Object time(Clock clock) { return Instant.now(clock); }"),
  },
  {
    rule: Rule.SILENT_CATCH,
    directory: "service",
    rejected: type("void run() { try { work(); } catch (IllegalStateException failure) {} }"),
    accepted: type(
      "void run() { try { work(); } catch (IllegalStateException failure) { /* already closed */ } }",
    ),
  },
];

for (const { rule, directory, rejected, accepted } of examples)
  test(`${rule} rejects and accepts the right code`, async () => {
    assert.ok((await rules(directory, rejected)).includes(rule));
    assert.ok(!(await rules(directory, accepted)).includes(rule));
  });

test("every rule has an example", () => {
  assert.deepEqual(new Set(examples.map((example) => example.rule)), new Set(Object.values(Rule)));
});

test("configuration may create shared collaborators", async () => {
  assert.deepEqual(await rules("config", type("Object mapper = new ObjectMapper();")), []);
});

test("commas of nested types and annotations are not parameters", async () => {
  const eight = `@Qualifier({"one", "two"}) Map<String, List<Integer>> values, ${parameters(LIMITS.constructorDependencies - 1)}`;
  assert.deepEqual(await rules("service", type(`Example(${eight}) {}`)), []);
});

test("the baseline accepts old places, rejects new ones and must shrink", () => {
  const finding = { rule: Rule.SYSTEM_CLOCK, line: 1, detail: "Instant.now()" };
  const baseline = { [Rule.SYSTEM_CLOCK]: { "A.java": 1 } };
  const compare = (count) =>
    compareWithBaseline(new Map([["A.java", Array(count).fill(finding)]]), baseline);
  assert.deepEqual(compare(1), { failures: [], outdated: [] });
  assert.equal(compare(2).failures.length, 1);
  assert.equal(compare(0).outdated.length, 1);
});

test("a cycle needs dependencies in both directions", () => {
  const file = (from, to) => ({
    packageName: `com.voltcanary.example.${from}`,
    source: `import com.voltcanary.example.${to}.Type;`,
  });
  const cycles = (...files) => packageCycles(packageDependencies(files));
  assert.deepEqual(cycles(file("service", "adapter")), []);
  assert.deepEqual(cycles(file("service", "adapter"), file("adapter", "service")), [
    "example.adapter <-> example.service",
  ]);
});
