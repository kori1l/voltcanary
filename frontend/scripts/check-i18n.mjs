import assert from "node:assert/strict";
import fs from "node:fs";
import path from "node:path";
import { fileURLToPath } from "node:url";
import { parse } from "@babel/parser";
import { readProperties, serviceArguments } from "./messageResources.mjs";

const root = fileURLToPath(new URL("../src/", import.meta.url));
const backend = fileURLToPath(new URL("../../backend/", import.meta.url));
const locales = path.join(root, "i18n/locales");
const SOURCE_LANGUAGE = "en";
const readJson = (file) => JSON.parse(fs.readFileSync(file, "utf8"));
const languages = Object.keys(readJson(path.join(root, "i18n/languages.json")));
const translations = languages.filter((language) => language !== SOURCE_LANGUAGE);
const en = readJson(path.join(locales, `${SOURCE_LANGUAGE}.json`));

const pluralForm = /_(zero|one|two|few|many|other)$/;
const pluralBase = (key) => key.replace(pluralForm, "");
const placeholders = (value) =>
  [...value.matchAll(/\{\{\s*([^},\s]+).*?\}\}/g)].map((match) => match[1]).sort();
const components = (text) => [...text.matchAll(/<([a-z]+\d+)>/g)].map((match) => match[1]).sort();
/** Counted messages have an `_other` form; each language adds the forms of its own plural rules. */
const counted = new Set(
  Object.keys(en)
    .filter((key) => key.endsWith("_other"))
    .map(pluralBase),
);
const expectedKeys = (language) => {
  const forms = new Intl.PluralRules(language).resolvedOptions().pluralCategories;
  return Object.keys(en)
    .filter((key) => !counted.has(pluralBase(key)))
    .concat([...counted].flatMap((base) => forms.map((form) => `${base}_${form}`)));
};

/** Explains which keys are missing or unknown, so that a new language is filled in step by step. */
function sameKeys(actual, expected, owner) {
  const present = new Set(actual);
  const known = new Set(expected);
  const missing = expected.filter((key) => !present.has(key));
  const unknown = actual.filter((key) => !known.has(key));
  assert.ok(
    missing.length + unknown.length === 0,
    `${owner}: missing ${missing.length} [${missing.slice(0, 10)}], unknown ${unknown.length} [${unknown.slice(0, 10)}]`,
  );
}

assert.deepEqual(
  fs.readdirSync(locales).sort(),
  languages.map((language) => `${language}.json`).sort(),
  "languages.json and the locales directory must list the same languages",
);
for (const language of languages) {
  const texts = readJson(path.join(locales, `${language}.json`));
  sameKeys(Object.keys(texts), expectedKeys(language), `${language}.json`);
  for (const [key, value] of Object.entries(texts)) {
    const owner = `${language}.json ${key}`;
    assert.equal(typeof value, "string", `${owner}: translation must be text`);
    assert.ok(value.trim(), `${owner}: translation must not be empty`);
    const original = en[key] ?? en[`${pluralBase(key)}_other`];
    assert.deepEqual(
      placeholders(value),
      placeholders(original),
      `${owner}: interpolation values must match`,
    );
    assert.deepEqual(
      components(value),
      components(original),
      `${owner}: rich-text components must match`,
    );
  }
}

const platformLanguage = fs.readFileSync(
  path.join(
    backend,
    "common/common-web/src/main/java/com/voltcanary/common/web/PlatformLanguage.java",
  ),
  "utf8",
);
assert.deepEqual(
  [...platformLanguage.matchAll(/^ {4}[A-Z_]+\("([^"]+)", "[^"]+"\)[,;]/gm)].map(
    (match) => match[1],
  ),
  languages,
  "PlatformLanguage and languages.json must list the same languages in the same order",
);

let serviceMessages = 0;
for (const service of fs.readdirSync(path.join(backend, "services"))) {
  const resources = path.join(backend, "services", service, "src/main/resources");
  if (!fs.existsSync(resources)) continue;
  const bundles = fs.readdirSync(resources).filter((name) => /-messages\.properties$/.test(name));
  for (const bundle of bundles) {
    const source = readProperties(path.join(resources, bundle));
    serviceMessages += Object.keys(source).length;
    for (const language of translations) {
      const name = bundle.replace(".properties", `_${language}.properties`);
      const file = path.join(resources, name);
      assert.ok(fs.existsSync(file), `${service}: ${name} is missing`);
      const texts = readProperties(file);
      sameKeys(Object.keys(texts), Object.keys(source), name);
      for (const [key, value] of Object.entries(texts)) {
        assert.ok(value.trim(), `${name} ${key}: translation must not be empty`);
        assert.deepEqual(
          serviceArguments(value),
          serviceArguments(source[key]),
          `${name} ${key}: inserted values must match, and %s values must keep their order`,
        );
        assert.ok(
          !/\{\d/.test(source[key]) || !value.replaceAll("''", "").includes("'"),
          `${name} ${key}: write an apostrophe as '' next to {0}, or the value is not inserted`,
        );
      }
    }
  }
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

// Catalogue fallback text is invariant in model/schema contracts; the key checks above cover every language.
const catalogueText = readProperties(
  path.join(
    backend,
    "services/dashboard-service/src/main/resources/widget-catalog-text.properties",
  ),
);
for (const [key, text] of Object.entries(catalogueText))
  assert.equal(en[key], text, `${key}: catalogue and UI English fallback must agree`);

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
  `Checked ${Object.keys(en).length} console and ${serviceMessages} service messages in ${languages.join(", ")}: keys, plurals, inserted values and source-language boundaries.`,
);
