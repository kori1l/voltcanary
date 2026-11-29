import assert from "node:assert/strict";
import path from "node:path";
import test from "node:test";
import { markdownIntegrity } from "./lib/docs-integrity.mjs";

test("rejects encoding drift and unresolved screenshot links", () => {
  const file = path.resolve("docs/current/example.md");
  assert.match(markdownIntegrity(new Uint8Array([0x96]), file, () => true)[0], /UTF-8/);
  assert.match(markdownIntegrity(Buffer.from("![Screen](missing.png)"), file, () => false)[0], /missing local link/);
});

test("resolves local links relative to their document and ignores remote links and anchors", () => {
  const file = path.resolve("docs/current/example.md");
  const expected = path.resolve("docs/current/image with spaces.png");
  const failures = markdownIntegrity(Buffer.from("![Screen](image%20with%20spaces.png)\n[Web](https://example.com)\n[Section](#local)"),
    file, candidate => candidate === expected);
  assert.deepEqual(failures, []);
});
