import assert from "node:assert/strict";
import { execFileSync } from "node:child_process";
import fs from "node:fs";
import os from "node:os";
import path from "node:path";
import { fileURLToPath } from "node:url";
import test from "node:test";

const script = fileURLToPath(new URL("./check-project-structure.ps1", import.meta.url));

function check(source, filename = "Example.java") {
  const root = fs.mkdtempSync(path.join(os.tmpdir(), "voltcanary-structure-"));
  try {
    const sourceDir = path.join(root, "backend/services/example/src/main/java/example");
    fs.mkdirSync(sourceDir, { recursive: true });
    fs.writeFileSync(path.join(sourceDir, filename), `package example;\n${source}`);
    return execFileSync("pwsh", ["-NoProfile", "-File", script, "-Root", root], {
      encoding: "utf8",
      stdio: "pipe",
    });
  } finally {
    fs.rmSync(root, { recursive: true, force: true });
  }
}

test("reports oversized plain adapters without a Spring annotation", () => {
  const output = check(`public class Example {\n${"\n".repeat(350)}}`);
  assert.match(output, /Oversized Java class/);
  assert.match(output, /Project structure checks passed/);
});

test("inspects the largest constructor overload, including package-private constructors", () => {
  const parameters = Array.from({ length: 9 }, (_, i) => `Object dependency${i}`).join(", ");
  const output = check(`public class Example {
    public Example() {}
    Example(${parameters}) {}
  }`);
  assert.match(output, /9 dependencies > 8/);
});

test("does not count nested generic and annotation commas as constructor parameters", () => {
  const output = check(`public class Example {
    public Example(
      @Qualifier(values = {"one", "two"}) java.util.Map<String, java.util.List<Integer>> values,
      Object a, Object b, Object c, Object d, Object e, Object f, Object g
    ) {}
  }`);
  assert.doesNotMatch(output, /Large Java constructor/);
});

test("retains hard structural failures", () => {
  assert.throws(
    () => check("@RestController public class Example {}"),
    (error) => {
      assert.notEqual(error.status, 0);
      assert.match(String(error.stderr), /Controller outside controller package/);
      return true;
    },
  );
});
