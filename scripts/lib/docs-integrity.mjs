import path from "node:path";

export function markdownIntegrity(bytes, filename, exists) {
  let source;
  try {
    source = new TextDecoder("utf-8", {fatal: true}).decode(bytes);
  } catch {
    return [`${filename}: document is not valid UTF-8`];
  }
  const failures = [];
  for (const [index, line] of source.split(/\r?\n/).entries()) {
    for (const match of line.matchAll(/\]\(([^)]+)\)/g)) {
      const target = match[1].replace(/^<|>$/g, "").split("#")[0];
      if (!target || /:|\*|\{/.test(target)) continue;
      let decoded;
      try { decoded = decodeURIComponent(target); } catch { decoded = target; }
      if (!exists(path.resolve(path.dirname(filename), decoded))) {
        failures.push(`${filename}:${index + 1}: missing local link ${target}`);
      }
    }
  }
  return failures;
}
