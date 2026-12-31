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

const textAttributes = new Set([
  "title",
  "label",
  "description",
  "placeholder",
  "aria-label",
  "data-label",
  "alt",
  "hint",
  "emptyTitle",
  "emptyMessage",
]);
/** Fields of confirmation dialogs, options and message values that are shown to a person. */
const textProperties = /^(?:label|title|description|impact|value\d)$/;
const messageSetters = /^set(?:\w*Error|\w*Message|Announcement)$/;
/** One letter is a unit or a separator, for example `${value} V`. */
const word = /[A-Za-z]{2}/;

/** Whether an expression can give text that is written in the code, not in a message file. */
function literalText(node) {
  switch (node?.type) {
    case "StringLiteral":
      return word.test(node.value) && !(node.value in en);
    case "TemplateLiteral":
      return (
        node.quasis.some((part) => word.test(part.value.raw)) || node.expressions.some(literalText)
      );
    case "ConditionalExpression":
      return literalText(node.consequent) || literalText(node.alternate);
    case "LogicalExpression":
      return (node.operator !== "&&" && literalText(node.left)) || literalText(node.right);
    case "BinaryExpression":
      return node.operator === "+" && (literalText(node.left) || literalText(node.right));
    default:
      return false;
  }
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
    if (node.type === "JSXAttribute" && textAttributes.has(node.name.name)) {
      const value =
        node.value?.type === "JSXExpressionContainer" ? node.value.expression : node.value;
      if (literalText(value))
        problems.push(
          `${file}:${node.loc.start.line}: extract ${node.name.name} into a translation`,
        );
    }
    if (
      (node.type === "JSXElement" || node.type === "JSXFragment") &&
      node.children.some(
        (child) => child.type === "JSXExpressionContainer" && literalText(child.expression),
      )
    )
      problems.push(`${file}:${node.loc.start.line}: extract visible text into a translation`);
    if (
      node.type === "JSXElement" &&
      node.openingElement.name.name === "option" &&
      !node.openingElement.attributes.some((attribute) => attribute.name?.name === "value") &&
      node.children.some(
        (child) =>
          child.type === "JSXExpressionContainer" &&
          child.expression.type === "CallExpression" &&
          ["t", "translate"].includes(child.expression.callee.name),
      )
    )
      problems.push(
        `${file}:${node.loc.start.line}: give the option a value, or the translated text is sent instead`,
      );
    if (
      node.type === "ObjectProperty" &&
      textProperties.test(node.key.name ?? "") &&
      literalText(node.value)
    )
      problems.push(`${file}:${node.loc.start.line}: extract ${node.key.name} into a translation`);
    if (
      node.type === "CallExpression" &&
      messageSetters.test(node.callee.name ?? "") &&
      node.arguments.some(literalText)
    )
      problems.push(`${file}:${node.loc.start.line}: extract the message into a translation`);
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
