#!/usr/bin/env node
/*
 * verify-prelude.mjs
 *
 * Host-side check for the QuickJS plugin prelude/loader. It stubs the six host
 * globals with a temp-directory implementation, evaluates the real prelude and
 * loader, loads plugins/session-notes/dist/backend.cjs, and runs
 * read-note -> save-note -> read-note for one session.
 *
 * Run with: node android-spike/quickjs/verify-prelude.mjs
 */
import assert from "node:assert/strict";
import crypto from "node:crypto";
import fs from "node:fs";
import os from "node:os";
import path from "node:path";
import vm from "node:vm";
import { fileURLToPath } from "node:url";

const here = path.dirname(fileURLToPath(import.meta.url));
const repoRoot = path.resolve(here, "..", "..");
const preludePath = path.join(repoRoot, "android/app/src/main/assets/plugins/quickjs-prelude.js");
const loaderPath = path.join(repoRoot, "android/app/src/main/assets/plugins/quickjs-loader.js");
const backendPath = path.join(repoRoot, "plugins/session-notes/dist/backend.cjs");

for (const file of [preludePath, loaderPath, backendPath]) {
  assert.ok(fs.existsSync(file), `missing ${file}`);
}

const sandbox = fs.mkdtempSync(path.join(os.tmpdir(), "lh-quickjs-prelude-"));

function resolveSandboxPath(target) {
  const relative = String(target).replace(/^\/+/, "");
  const resolved = path.resolve(sandbox, relative);
  if (resolved !== sandbox && !resolved.startsWith(sandbox + path.sep)) {
    throw new Error(`path escapes sandbox: ${target}`);
  }
  return resolved;
}

const hostGlobals = {
  __lhFsRead(target) {
    try {
      return fs.readFileSync(resolveSandboxPath(target), "utf8");
    } catch (error) {
      if (error.code === "ENOENT" || error.code === "EISDIR") return null;
      throw error;
    }
  },
  __lhFsWrite(target, text) {
    try {
      const resolved = resolveSandboxPath(target);
      fs.mkdirSync(path.dirname(resolved), { recursive: true });
      fs.writeFileSync(resolved, String(text), "utf8");
      return true;
    } catch {
      return false;
    }
  },
  __lhFsExists(target) {
    try {
      return fs.existsSync(resolveSandboxPath(target));
    } catch {
      return false;
    }
  },
  __lhFsDelete(target) {
    try {
      fs.rmSync(resolveSandboxPath(target), { force: false });
      return true;
    } catch {
      return false;
    }
  },
  __lhSha256Hex(text) {
    return crypto.createHash("sha256").update(String(text), "utf8").digest("hex");
  },
  __lhRandomUUID() {
    return crypto.randomUUID();
  },
};

const touched = [...Object.keys(hostGlobals), "__lhBackendSource", "__lhBackendContext",
  "__lhHandleBackend", "__lhDisposeBackend", "module", "exports", "require",
  "Buffer", "TextEncoder", "TextDecoder"];
const saved = new Map(touched.map(name => [name, Object.getOwnPropertyDescriptor(globalThis, name)]));

function restoreGlobals() {
  for (const [name, descriptor] of saved) {
    if (descriptor) Object.defineProperty(globalThis, name, descriptor);
    else delete globalThis[name];
  }
}

const evaluate = file => vm.runInThisContext(fs.readFileSync(file, "utf8"), { filename: file });

async function main() {
  Object.assign(globalThis, hostGlobals);
  globalThis.__lhBackendSource = fs.readFileSync(backendPath, "utf8");
  globalThis.__lhBackendContext = {
    dataDirectory: "sessions",
    sessions: [{ id: "session-1", kind: "teach" }],
  };

  evaluate(preludePath);
  console.log("PASS prelude evaluated");

  evaluate(loaderPath);
  assert.equal(typeof globalThis.__lhHandleBackend, "function");
  console.log("PASS loader evaluated and __lhHandleBackend exposed");

  const call = async (operation, input) => {
    const raw = await globalThis.__lhHandleBackend(operation, input === undefined ? undefined : JSON.stringify(input));
    assert.equal(typeof raw, "string", "handler must resolve to a JSON string");
    return JSON.parse(raw);
  };

  const before = await call("read-note", { sessionId: "session-1" });
  assert.deepEqual(before, { text: "", revision: null });
  console.log("PASS read-note before save: empty text, null revision");

  const note = "# Session notes\n\nLine one.\nUnicode: café — 日本語.\n";
  const saved = await call("save-note", { sessionId: "session-1", text: note, expected: null });
  assert.equal(saved.status, "saved");
  assert.match(saved.revision, /^[a-f0-9]{64}$/);
  console.log(`PASS save-note created a revision (${saved.revision.slice(0, 12)}…)`);

  const after = await call("read-note", { sessionId: "session-1" });
  assert.equal(after.text, note, "note text must round-trip");
  assert.equal(after.revision, saved.revision, "revision must match the saved hash");
  assert.notEqual(after.revision, before.revision, "revision must change after save");
  console.log("PASS read-note after save: text round-tripped and revision changed");

  assert.equal(
    fs.readFileSync(path.join(sandbox, "sessions", "session-1.md"), "utf8"),
    note,
    "note file on disk must hold the saved text",
  );
  console.log("PASS sandbox file holds the saved text");

  const conflict = await call("save-note", { sessionId: "session-1", text: "stale", expected: null });
  assert.equal(conflict.status, "conflict");
  console.log("PASS save-note with a stale revision reports conflict");

  const unknown = await call("missing-operation", {});
  assert.match(unknown.error, /Unknown backend operation/);
  console.log("PASS unknown operation resolves to {error} JSON");

  assert.equal(globalThis.require("node:path").join("a", "b", "..", "c"), "a/c");
  assert.throws(() => globalThis.require("node:fs/promises").readFile, /node:fs\/promises\.readFile is not supported/);
  assert.throws(() => globalThis.require("node:http"), /module 'node:http' is not available/);
  console.log("PASS path.join normalizes and unsupported members are refused");

  await globalThis.__lhDisposeBackend();
  console.log("PASS backend disposed");
}

try {
  await main();
  console.log("PASS all prelude/loader checks passed");
} finally {
  restoreGlobals();
  fs.rmSync(sandbox, { recursive: true, force: true });
}
