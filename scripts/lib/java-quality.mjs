export const LIMITS = {
  classLines: 350,
  methodLines: 80,
  constructorDependencies: 8,
};

/** Every rule is counted per file. The baseline holds the places that existed when it was added. */
export const Rule = Object.freeze({
  SERVICE_PERSISTENCE: "service-persistence",
  SERVICE_MESSAGING: "service-messaging",
  SERVICE_HTTP: "service-http",
  CONTROLLER_ADAPTER: "controller-adapter",
  REPOSITORY_UPWARD: "repository-upward",
  INJECTION_ANNOTATION: "injection-annotation",
  HAND_MADE_COLLABORATOR: "hand-made-collaborator",
  CLASS_SIZE: "class-size",
  METHOD_SIZE: "method-size",
  CONSTRUCTOR_SIZE: "constructor-size",
  CASE_WITHOUT_LOCALE: "case-without-locale",
  SYSTEM_CLOCK: "system-clock",
  SILENT_CATCH: "silent-catch",
});

const HINTS = {
  [Rule.SERVICE_PERSISTENCE]: "move SQL and EntityManager into a repository",
  [Rule.SERVICE_MESSAGING]: "publish through a producer or a port",
  [Rule.SERVICE_HTTP]: "throw an ApplicationFailure; HTTP belongs to controllers and clients",
  [Rule.CONTROLLER_ADAPTER]: "call a service or a port",
  [Rule.REPOSITORY_UPWARD]: "a repository must not know services, controllers or their DTOs",
  [Rule.INJECTION_ANNOTATION]: "use constructor injection and typed settings",
  [Rule.HAND_MADE_COLLABORATOR]: "inject the shared mapper or client, or create it in config",
  [Rule.CLASS_SIZE]: `more than ${LIMITS.classLines} lines; separate responsibilities`,
  [Rule.METHOD_SIZE]: `more than ${LIMITS.methodLines} lines; extract steps`,
  [Rule.CONSTRUCTOR_SIZE]: `more than ${LIMITS.constructorDependencies} dependencies`,
  [Rule.CASE_WITHOUT_LOCALE]: "pass Locale.ROOT",
  [Rule.SYSTEM_CLOCK]: "read the time from an injected Clock",
  [Rule.SILENT_CATCH]: "handle the failure or state the reason in a comment",
};

const PERSISTENCE =
  /^org\.springframework\.jdbc\.core\.|^java\.sql\.(?!Timestamp$)|^javax\.sql\.|^jakarta\.persistence\.(EntityManager|Query|TypedQuery)$/;
const MESSAGING = /^org\.springframework\.kafka\.|^org\.apache\.kafka\./;
const HTTP =
  /^org\.springframework\.(http\.(HttpStatus|HttpStatusCode|ResponseEntity)|web\.(server|bind|servlet)\.)/;
const CLOCK_TYPES = /^(Instant|LocalDate|LocalDateTime|OffsetDateTime|ZonedDateTime)$/;
const COLLABORATORS = /(^|\.)(ObjectMapper|JsonMapper|RestTemplate|JdbcTemplate|NamedParameterJdbcTemplate)$/;
const QUALIFIED = new Set(["scoped_type_identifier", "scoped_identifier", "field_access"]);

const named = (node) => node.namedChildren ?? [];
const childOf = (node, type) => named(node).find((child) => child.type === type);
const lineCount = (node) => node.end.row - node.start.row + 1;

export function qualityFindings(relative, source, ast) {
  const findings = [];
  const add = (rule, node, detail) =>
    findings.push({ rule, line: (node?.start?.row ?? 0) + 1, detail });
  const businessLayer = /\/(service|application|domain)\//.test(relative);
  const configuration = /\/config\/|Configuration\.java$/.test(relative);

  function reference(node, name) {
    if (businessLayer) {
      if (PERSISTENCE.test(name)) add(Rule.SERVICE_PERSISTENCE, node, name);
      if (MESSAGING.test(name)) add(Rule.SERVICE_MESSAGING, node, name);
      if (HTTP.test(name)) add(Rule.SERVICE_HTTP, node, name);
    }
    if (relative.includes("/controller/") && /^com\.voltcanary\..*\.adapter\./.test(name))
      add(Rule.CONTROLLER_ADAPTER, node, name);
    if (
      relative.includes("/repository/") &&
      /^com\.voltcanary\.(?!common\.).*\.(dto|service|controller)\./.test(name)
    )
      add(Rule.REPOSITORY_UPWARD, node, name);
  }

  function declaration(node) {
    const name = childOf(node, "identifier")?.value;
    const parameters = named(childOf(node, "formal_parameters") ?? {}).filter((child) =>
      child.type.includes("parameter"),
    );
    if (lineCount(node) > LIMITS.methodLines) add(Rule.METHOD_SIZE, node, name);
    if (
      node.type === "constructor_declaration" &&
      parameters.length > LIMITS.constructorDependencies
    )
      add(Rule.CONSTRUCTOR_SIZE, node, `${name} has ${parameters.length}`);
  }

  function requiredArguments(node) {
    const modifiers = childOf(node, "modifiers")?.value ?? "";
    if (!modifiers.includes("@RequiredArgsConstructor")) return;
    const fields = named(childOf(node, "class_body") ?? {}).filter(
      (child) =>
        child.type === "field_declaration" &&
        /\bfinal\b/.test(childOf(child, "modifiers")?.value ?? "") &&
        !/\bstatic\b/.test(childOf(child, "modifiers")?.value ?? "") &&
        !child.value.includes("="),
    );
    if (fields.length > LIMITS.constructorDependencies)
      add(Rule.CONSTRUCTOR_SIZE, node, `generated constructor has ${fields.length}`);
  }

  function call(node) {
    const parts = named(node).filter((child) => child.type !== "argument_list");
    const method = parts.at(-1)?.value;
    const receiver = parts
      .slice(0, -1)
      .map((part) => part.value)
      .join(".");
    const withoutArguments = named(childOf(node, "argument_list") ?? {}).length === 0;
    if (withoutArguments && /^to(Lower|Upper)Case$/.test(method))
      add(Rule.CASE_WITHOUT_LOCALE, node, method);
    if (withoutArguments && method === "now" && CLOCK_TYPES.test(receiver.split(".").at(-1)))
      add(Rule.SYSTEM_CLOCK, node, `${receiver}.now()`);
    if (method === "currentTimeMillis" && receiver === "System")
      add(Rule.SYSTEM_CLOCK, node, "System.currentTimeMillis()");
    if (!configuration && /(^|\.)(RestClient|JsonMapper)$/.test(receiver) && /^(create|builder)$/.test(method))
      add(Rule.HAND_MADE_COLLABORATOR, node, `${receiver}.${method}()`);
  }

  function visit(node) {
    if (node.type === "package_declaration") return;
    if (node.type === "import_declaration") {
      reference(node, node.value.replace(/^import\s+(static\s+)?/, "").replace(/;$/, ""));
      return;
    }
    if (QUALIFIED.has(node.type) && /^(com|org|java|javax|jakarta)\./.test(node.value))
      reference(node, node.value);
    if (/^(marker_)?annotation$/.test(node.type)) {
      const name = named(node)[0]?.value.split(".").at(-1);
      if (name === "Autowired" || (name === "Value" && !configuration))
        add(Rule.INJECTION_ANNOTATION, node, `@${name}`);
    }
    if (/^(method|constructor)_declaration$/.test(node.type)) declaration(node);
    if (node.type === "class_declaration") requiredArguments(node);
    if (node.type === "method_invocation") call(node);
    if (node.type === "object_creation_expression" && !configuration) {
      const type = named(node).find((child) => child.type.includes("type"))?.value ?? "";
      if (COLLABORATORS.test(type)) add(Rule.HAND_MADE_COLLABORATOR, node, `new ${type}`);
    }
    if (node.type === "catch_clause") {
      const block = childOf(node, "block");
      if (block && /^\{\s*\}$/.test(block.value)) add(Rule.SILENT_CATCH, node, "empty catch");
    }
    for (const child of named(node)) visit(child);
  }

  visit(ast);
  const lines = source.replace(/\r?\n$/, "").split("\n").length;
  if (lines > LIMITS.classLines) add(Rule.CLASS_SIZE, ast, `${lines} lines`);
  return findings;
}

export function countByRule(findingsByFile) {
  const counts = {};
  for (const [file, findings] of findingsByFile)
    for (const { rule } of findings) {
      counts[rule] ??= {};
      counts[rule][file] = (counts[rule][file] ?? 0) + 1;
    }
  return counts;
}

/** New places fail. Removed places fail as well until the baseline is reduced, so it only shrinks. */
export function compareWithBaseline(findingsByFile, baseline) {
  const failures = [];
  const counts = countByRule(findingsByFile);
  for (const [file, findings] of findingsByFile)
    for (const rule of new Set(findings.map((finding) => finding.rule))) {
      const allowed = baseline[rule]?.[file] ?? 0;
      if (counts[rule][file] <= allowed) continue;
      const places = findings
        .filter((finding) => finding.rule === rule)
        .map((finding) => `${finding.line} (${finding.detail})`);
      failures.push(
        `${file}: ${rule}: ${counts[rule][file]} places, ${allowed} accepted; ${HINTS[rule]}. ` +
          `Lines ${places.join(", ")}`,
      );
    }
  const outdated = [];
  for (const [rule, files] of Object.entries(baseline))
    for (const [file, allowed] of Object.entries(files)) {
      const current = counts[rule]?.[file] ?? 0;
      if (current < allowed) outdated.push(`${file}: ${rule}: ${allowed} accepted, ${current} left`);
    }
  return { failures, outdated };
}

/** Direct dependencies between the top packages of one service that point both ways. */
export function packageCycles(dependencies) {
  const cycles = new Set();
  for (const [from, targets] of dependencies)
    for (const to of targets)
      if (from < to && dependencies.get(to)?.has(from)) cycles.add(`${from} <-> ${to}`);
  return [...cycles].sort();
}

export function packageDependencies(files) {
  const dependencies = new Map();
  for (const { packageName, source } of files) {
    const [, , service, area] = packageName.split(".");
    if (!area) continue;
    const from = `${service}.${area}`;
    if (!dependencies.has(from)) dependencies.set(from, new Set());
    for (const match of source.matchAll(new RegExp(`com\\.voltcanary\\.${service}\\.([a-z]\\w*)\\.`, "g")))
      if (match[1] !== area) dependencies.get(from).add(`${service}.${match[1]}`);
  }
  return dependencies;
}
