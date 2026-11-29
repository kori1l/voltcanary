import fs from "node:fs";
import path from "node:path";
import { fileURLToPath } from "node:url";
import { markdownIntegrity } from "./lib/docs-integrity.mjs";

const root = fileURLToPath(new URL("../", import.meta.url));
function documents(directory) {
  return fs.readdirSync(directory, {withFileTypes: true}).flatMap(entry => {
    const file = path.join(directory, entry.name);
    return entry.isDirectory() ? documents(file) : entry.name.endsWith(".md") ? [file] : [];
  });
}
const files = [path.join(root, "README.md"), ...documents(path.join(root, "docs/current"))];
const failures = files.flatMap(file => markdownIntegrity(fs.readFileSync(file), file, fs.existsSync));
if (failures.length) {
  console.error(failures.join("\n"));
  process.exitCode = 1;
} else console.log(`Documentation integrity passed for ${files.length} current documents.`);
