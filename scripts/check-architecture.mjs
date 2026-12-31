import fs from "node:fs/promises";
import path from "node:path";
import { fileURLToPath } from "node:url";
import java from "prettier-plugin-java";
import { javaViolations } from "./lib/java-boundaries.mjs";
import {
  compareWithBaseline,
  countByRule,
  packageCycles,
  packageDependencies,
  qualityFindings,
} from "./lib/java-quality.mjs";

const root = path.resolve(path.dirname(fileURLToPath(import.meta.url)), "..");
const baselineFile = path.join(root, "scripts/java-quality-baseline.json");
const reduceBaseline = process.argv.includes("--reduce-baseline");

async function filesUnder(directory, suffix) {
  const files = [];
  for (const entry of await fs.readdir(directory, { withFileTypes: true })) {
    if (["target", "node_modules", ".git"].includes(entry.name)) continue;
    const filename = path.join(directory, entry.name);
    if (entry.isDirectory()) files.push(...(await filesUnder(filename, suffix)));
    else if (entry.name.endsWith(suffix)) files.push(filename);
  }
  return files;
}

const violations = [];
let sources = 0;
const findings = new Map();
const serviceSources = [];
for (const filename of await filesUnder(path.join(root, "backend"), ".java")) {
  if (!filename.replaceAll("\\", "/").includes("/src/main/java/")) continue;
  const source = await fs.readFile(filename, "utf8");
  const ast = await java.parsers.java.parse(source);
  const relative = path.relative(root, filename).replaceAll("\\", "/");
  violations.push(...javaViolations(relative, ast));
  const fileFindings = qualityFindings(relative, source, ast);
  if (fileFindings.length) findings.set(relative, fileFindings);
  const packageName = source.match(/^package ([\w.]+);/m)?.[1];
  if (packageName && relative.startsWith("backend/services/"))
    serviceSources.push({ packageName, source });
  sources++;
}

for (const filename of await filesUnder(path.join(root, "backend/services"), "pom.xml")) {
  const module = path.basename(path.dirname(filename));
  const xml = await fs.readFile(filename, "utf8");
  for (const dependency of xml.matchAll(/<dependency>([\s\S]*?)<\/dependency>/g)) {
    const artifact = dependency[1].match(/<artifactId>([^<]+)<\/artifactId>/)?.[1];
    if (
      artifact?.endsWith("-service") &&
      artifact !== module &&
      !/<scope>test<\/scope>/.test(dependency[1])
    ) {
      violations.push(
        `${path.relative(root, filename)}: runtime dependency on another service: ${artifact}`,
      );
    }
  }
}

const baseline = JSON.parse(await fs.readFile(baselineFile, "utf8"));
const { failures, outdated } = compareWithBaseline(findings, baseline.places);
violations.push(...failures);
const cycles = packageCycles(packageDependencies(serviceSources));
for (const cycle of cycles)
  if (!baseline.packageCycles.includes(cycle)) violations.push(`new package cycle: ${cycle}`);
outdated.push(
  ...baseline.packageCycles
    .filter((cycle) => !cycles.includes(cycle))
    .map((cycle) => `package cycle is gone: ${cycle}`),
);
if (outdated.length && reduceBaseline && !violations.length) {
  const reduced = { places: countByRule(findings), packageCycles: cycles };
  await fs.writeFile(baselineFile, `${JSON.stringify(reduced, null, 2)}\n`);
  console.log(`Baseline reduced: ${outdated.length} entries.`);
} else {
  violations.push(
    ...outdated.map((entry) => `${entry}; run npm run architecture:reduce-baseline`),
  );
}

if (violations.length) {
  console.error(violations.join("\n"));
  process.exitCode = 1;
} else {
  console.log(`Architecture boundaries passed for ${sources} Java sources.`);
}
