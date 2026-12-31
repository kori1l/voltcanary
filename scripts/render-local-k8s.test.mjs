import assert from "node:assert/strict";
import { execFileSync } from "node:child_process";
import fs from "node:fs";
import os from "node:os";
import path from "node:path";
import { fileURLToPath } from "node:url";
import test from "node:test";

const powershell = process.platform === "win32" ? "powershell" : "pwsh";

const script = fileURLToPath(new URL("./render-local-k8s.ps1", import.meta.url));

test("workspace mounts derive from the supplied checkout, including spaces", () => {
  const root = fs.mkdtempSync(path.join(os.tmpdir(), "voltcanary workspace "));
  try {
    for (const name of ["backend", "frontend", "ml-service"]) fs.mkdirSync(path.join(root, name));
    const output = execFileSync(powershell, ["-NoProfile", "-ExecutionPolicy", "Bypass", "-File", script,
      "-WorkspaceRoot", root, "-PathStyle", "Native", "-PathsOnly"], {encoding: "utf8"});
    const paths = JSON.parse(output);
    assert.equal(paths.__VOLT_BACKEND_WORKSPACE__, path.join(root, "backend").replaceAll("\\", "/"));
    assert.equal(paths.__VOLT_ML_WORKSPACE__, path.join(root, "ml-service").replaceAll("\\", "/"));
    assert.equal(Object.keys(paths).length, 3);
  } finally {
    fs.rmSync(root, {recursive: true, force: true});
  }
});

test("rendered YAML quotes workspace paths without invoking a cluster", () => {
  const root = fs.mkdtempSync(path.join(os.tmpdir(), "voltcanary # workspace "));
  try {
    for (const name of ["backend", "frontend", "ml-service"]) fs.mkdirSync(path.join(root, name));
    const output = execFileSync(powershell, ["-NoProfile", "-ExecutionPolicy", "Bypass", "-Command", `
      function kubectl { $global:LASTEXITCODE = 0; 'volumes:'; '  - hostPath:'; '      path: __VOLT_BACKEND_WORKSPACE__' }
      & $env:VOLT_RENDER_SCRIPT -WorkspaceRoot $env:VOLT_RENDER_ROOT -PathStyle Native
    `], { encoding: "utf8", env: { ...process.env, VOLT_RENDER_ROOT: root, VOLT_RENDER_SCRIPT: script } });
    const line = output.split("\n").find(value => value.includes("path:"));
    assert.equal(JSON.parse(line.trim().slice(6)), path.join(root, "backend").replaceAll("\\", "/"));
  } finally { fs.rmSync(root, { recursive: true, force: true }); }
});
