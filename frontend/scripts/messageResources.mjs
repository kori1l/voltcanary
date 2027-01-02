import fs from "node:fs";

/** Reads a message file in the .properties format used by the services (UTF-8, one entry per line). */
export function readProperties(file) {
  const entries = {};
  for (const line of fs.readFileSync(file, "utf8").split(/\r?\n/)) {
    if (!line.trim() || line.startsWith("#")) continue;
    const separator = line.indexOf("=");
    if (separator < 1) throw new Error(`${file}: use one key=value per line: ${line}`);
    const key = line.slice(0, separator).trim();
    if (key in entries) throw new Error(`${file}: ${key} is repeated`);
    entries[key] = line.slice(separator + 1).trimStart();
  }
  return entries;
}

/** The values a service inserts: {0} in any order, %s and %d strictly in the given order. */
export function serviceArguments(text) {
  const positional = [...text.matchAll(/\{\d+[^}]*\}/g)].map((match) => match[0]).sort();
  const sequential = [...text.matchAll(/%(?:\d+\$)?[-+,0]*\d*(?:\.\d+)?[a-zA-Z%]/g)].map(
    (match) => match[0],
  );
  return [...new Set(positional), ...sequential];
}
