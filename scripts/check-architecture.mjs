import fs from "node:fs/promises";
import path from "node:path";
import { fileURLToPath } from "node:url";
import java from "prettier-plugin-java";
import { javaViolations } from "./lib/java-boundaries.mjs";

const root = path.resolve(path.dirname(fileURLToPath(import.meta.url)), "..");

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
for (const filename of await filesUnder(path.join(root, "backend"), ".java")) {
  if (!filename.replaceAll("\\", "/").includes("/src/main/java/")) continue;
  const source = await fs.readFile(filename, "utf8");
  const ast = await java.parsers.java.parse(source);
  violations.push(...javaViolations(path.relative(root, filename).replaceAll("\\", "/"), ast));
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

if (violations.length) {
  console.error(violations.join("\n"));
  process.exitCode = 1;
} else {
  console.log(`Architecture boundaries passed for ${sources} Java sources.`);
}
