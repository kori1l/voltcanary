export function javaViolations(relative, ast) {
  const violations = [];
  const imports = ast.namedChildren.filter((node) => node.type === "import_declaration");
  const dependencies = new Set(imports.map((node) => node.value));
  function collectQualifiedReferences(node) {
    if (["package_declaration", "import_declaration"].includes(node.type)) return;
    if (
      ["scoped_type_identifier", "scoped_identifier", "field_access"].includes(node.type) &&
      /^(com\.voltcanary|org\.springframework|jakarta\.persistence|software\.amazon|com\.amazonaws|java\.sql|javax\.sql)\./.test(
        node.value,
      )
    ) {
      dependencies.add(node.value);
    }
    for (const child of node.namedChildren ?? []) collectQualifiedReferences(child);
  }
  collectQualifiedReferences(ast);
  for (const name of dependencies) {
    if (
      relative.includes("/domain/") &&
      /\.(controller|repository|dto|service)\.|org\.springframework\.(web|kafka)|software\.amazon|com\.amazonaws/.test(
        name,
      )
    ) {
      violations.push(`${relative}: domain depends on an adapter/application contract: ${name}`);
    }
    if (
      relative.includes("/orchestration/plan/") &&
      /\.adapter\.|org\.springframework\.(jdbc|web|kafka)|(?:java|javax)\.sql\./.test(name)
    ) {
      violations.push(`${relative}: plan policy depends on infrastructure: ${name}`);
    }
    if (
      /\/(configurable|variable)\/application\//.test(relative) &&
      /\.adapter\.|\.repository\.|org\.springframework\.jdbc|(?:java|javax)\.sql\./.test(name)
    ) violations.push(`${relative}: application depends on persistence: ${name}`);
    if (relative.includes("/dashboard/port/") && /\.dashboard\.query\./.test(name))
      violations.push(`${relative}: dashboard port depends on query implementation: ${name}`);
    if (
      relative.includes("/controller/") &&
      /\.repository\.|\b(JdbcTemplate|EntityManager|KafkaTemplate)\b/.test(name)
    ) {
      violations.push(`${relative}: controller accesses infrastructure directly: ${name}`);
    }
    if (
      relative.includes("/common-business-contracts/") &&
      !/^(?:import (?:static )?)?java\./.test(name)
    ) {
      violations.push(
        `${relative}: shared business contracts must be infrastructure independent: ${name}`,
      );
    }
  }
  return violations;
}
