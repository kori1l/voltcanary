import assert from "node:assert/strict";
import fs from "node:fs";
import path from "node:path";
import { fileURLToPath } from "node:url";
import { parse } from "@babel/parser";

const root = fileURLToPath(new URL("../src/", import.meta.url));
const locales = path.join(root, "i18n/locales");
const en = JSON.parse(fs.readFileSync(path.join(locales, "en.json"), "utf8"));
const ru = JSON.parse(fs.readFileSync(path.join(locales, "ru.json"), "utf8"));
const pluralBase = (key) => key.replace(/_(?:zero|one|two|few|many|other)$/, "");
const placeholders = (value) =>
  [...value.matchAll(/\{\{\s*([^},\s]+).*?\}\}/g)].map((match) => match[1]).sort();
const bases = (resource) => [...new Set(Object.keys(resource).map(pluralBase))].sort();
assert.deepEqual(bases(ru), bases(en), "English and Russian message keys must match");
for (const [key, value] of Object.entries(ru)) {
  assert.equal(typeof value, "string", `${key}: translation must be text`);
  assert.ok(value.trim(), `${key}: translation must not be empty`);
  const original = en[key] ?? en[`${pluralBase(key)}_other`];
  assert.deepEqual(
    placeholders(value),
    placeholders(original),
    `${key}: interpolation values must match`,
  );
  const components = (text) => [...text.matchAll(/<([a-z]+\d+)>/g)].map((match) => match[1]).sort();
  assert.deepEqual(
    components(value),
    components(original),
    `${key}: rich-text components must match`,
  );
}

function files(directory) {
  return fs.readdirSync(directory, { withFileTypes: true }).flatMap((entry) => {
    if (["node_modules", "target", ".venv", "__pycache__"].includes(entry.name)) return [];
    const name = path.join(directory, entry.name);
    return entry.isDirectory() ? files(name) : [name];
  });
}

function visit(node, check) {
  if (!node || typeof node !== "object") return;
  if (node.type) check(node);
  for (const [key, value] of Object.entries(node)) {
    if (["loc", "comments", "tokens", "errors"].includes(key)) continue;
    if (Array.isArray(value)) value.forEach((child) => visit(child, check));
    else if (value && typeof value === "object") visit(value, check);
  }
}

// Catalogue fallback text is invariant in model/schema contracts; UI keys must cover both locales.
const catalogueText = fs.readFileSync(
  fileURLToPath(
    new URL(
      "../../backend/services/dashboard-service/src/main/resources/widget-catalog-text.properties",
      import.meta.url,
    ),
  ),
  "utf8",
);
for (const line of catalogueText
  .split(/\r?\n/)
  .filter((value) => value && !value.startsWith("#"))) {
  const separator = line.indexOf("=");
  assert.ok(separator > 0, "Catalogue text must use one UTF-8 key=value per line");
  const key = line.slice(0, separator);
  assert.equal(
    en[key],
    line.slice(separator + 1),
    `${key}: catalogue and UI English fallback must agree`,
  );
  assert.equal(typeof ru[key], "string", `${key}: catalogue key requires a Russian translation`);
}

const problems = [];
for (const file of files(root).filter((name) => /\.tsx?$/.test(name))) {
  const source = fs.readFileSync(file, "utf8");
  if (/\p{Script=Cyrillic}/u.test(source))
    problems.push(`${file}: move multilingual text to a resource or test fixture`);
  if (/\.test\.|[/\\]test[/\\]/.test(file)) continue;
  const ast = parse(source, {
    sourceType: "module",
    plugins: file.endsWith(".tsx") ? ["typescript", "jsx"] : ["typescript"],
  });
  visit(ast, (node) => {
    if (node.type === "JSXText" && /[A-Za-z]/.test(node.value)) {
      problems.push(`${file}:${node.loc.start.line}: extract visible text into a translation`);
    }
    if (
      node.type === "JSXAttribute" &&
      [
        "title",
        "label",
        "description",
        "placeholder",
        "aria-label",
        "alt",
        "hint",
        "emptyTitle",
        "emptyMessage",
      ].includes(node.name.name) &&
      node.value?.type === "StringLiteral" &&
      /[A-Za-z]/.test(node.value.value)
    ) {
      problems.push(`${file}:${node.loc.start.line}: extract ${node.name.name} into a translation`);
    }
    if (
      node.type === "CallExpression" &&
      ["t", "translate"].includes(node.callee.name) &&
      node.arguments[0]?.type === "StringLiteral"
    ) {
      const key = node.arguments[0].value;
      if (!(key in en) && !(`${key}_other` in en))
        problems.push(`${file}:${node.loc.start.line}: unknown message key ${key}`);
    }
  });
}
for (const directory of ["../../backend", "../../ml-service/app"]) {
  for (const file of files(fileURLToPath(new URL(directory, import.meta.url))).filter((name) =>
    /\.(?:java|py)$/.test(name),
  )) {
    if (/\p{Script=Cyrillic}/u.test(fs.readFileSync(file, "utf8")))
      problems.push(`${file}: move multilingual text to a resource or test fixture`);
  }
}
assert.deepEqual(problems, [], problems.join("\n"));
console.log(
  `Checked ${Object.keys(en).length} English messages, Russian plurals, interpolation and source-language boundaries.`,
);
