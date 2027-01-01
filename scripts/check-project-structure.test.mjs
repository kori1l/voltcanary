import assert from "node:assert/strict";
import { execFileSync } from "node:child_process";
import fs from "node:fs";
import os from "node:os";
import path from "node:path";
import { fileURLToPath } from "node:url";
import test from "node:test";

const script = fileURLToPath(new URL("./check-project-structure.ps1", import.meta.url));

const powershell = process.platform === "win32" ? "powershell" : "pwsh";

function check(source, module = "services/example") {
  const root = fs.mkdtempSync(path.join(os.tmpdir(), "voltcanary-structure-"));
  try {
    const sourceDir = path.join(root, "backend", module, "src/main/java/example");
    fs.mkdirSync(sourceDir, { recursive: true });
    fs.writeFileSync(path.join(sourceDir, "Example.java"), `package example;\n${source}`);
    return execFileSync(powershell, ["-NoProfile", "-ExecutionPolicy", "Bypass", "-File", script, "-Root", root], {
      encoding: "utf8",
      stdio: "pipe",
    });
  } finally {
    fs.rmSync(root, { recursive: true, force: true });
  }
}

test("accepts a class in the right place", () => {
  assert.match(check("public class Example {}"), /Project structure checks passed/);
});

test("covers the shared modules", () => {
  assert.throws(
    () => check("@Entity public class Example {}", "common/common-web"),
    /JPA entity outside domain package/,
  );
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
