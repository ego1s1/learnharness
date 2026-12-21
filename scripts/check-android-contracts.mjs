#!/usr/bin/env node
// Drift detector between the TypeScript contracts upstream and the Kotlin
// contracts the Android app was ported from. Run after pulling upstream:
//   node scripts/check-android-contracts.mjs
// Exit 1 lists every interface field that exists on one side only. Update
// the Kotlin class it names, then run the Android unit tests. See
// docs/android-sync.md.
import { readFileSync, existsSync } from "node:fs";
import { join, dirname } from "node:path";
import { fileURLToPath } from "node:url";

const root = join(dirname(fileURLToPath(import.meta.url)), "..");

// TS file to Kotlin file pairs. Keep in sync with docs/android-sync.md.
const PAIRS = [
  ["src/core/contracts/chat.ts", "android/app/src/main/java/learnharness/contracts/ChatRecords.kt"],
  ["src/core/contracts/plan.ts", "android/app/src/main/java/learnharness/contracts/Plan.kt"],
  ["src/core/settings.ts", "android/app/src/main/java/learnharness/contracts/Settings.kt"],
];

// Classes the Kotlin port deliberately reshapes. Keyed by TS name.
const SKIP_CLASS = new Set([
  "ChatListItem", // Kotlin holds the summary by composition, not extension.
  "ServerEvents",
  "ArtifactPartProps", // Desktop React props, no Android surface.
  "ModelsNotConfigured", // Error envelope, lands with provider error mapping.
  "ProviderKeyMissing", // Error envelope, lands with provider error mapping.
  "PartsCarrier", // Structural parameter type for a derivation helper.
  "DerivedPlanStatuses", // Computed state, derived on device from the tree.
  "PlanToolResult", // Tool payload shape inside opaque details.
]);

// Kotlin-only fields kept on purpose.
const EXTRA_OK = {
  UserSettings: ["extra"], // Unknown top-level keys preserved verbatim.
};

// Field-level divergences: TS name -> Kotlin name when they differ on purpose.
const FIELD_RENAME = {
  // Kotlin LhMessage subtypes carry role-specific names, see ChatRecords.kt.
  ChatRecord: {},
};

function tsInterfaces(path) {
  const text = readFileSync(join(root, path), "utf8");
  const out = new Map();
  const re = /(?:export\s+)?interface\s+(\w+)(?:\s+extends\s+[\w<>, ]+)?\s*\{([\s\S]*?)\n\}/g;
  let m;
  while ((m = re.exec(text)) !== null) {
    const [, name, body] = m;
    const fields = [];
    let depth = 0;
    for (const line of body.split("\n")) {
      const fm = line.match(/^\s*(?:readonly\s+)?([A-Za-z_$][\w$]*)(\?)?\s*:/);
      if (fm && depth === 0) fields.push(fm[1]);
      depth += (line.match(/\{/g) ?? []).length - (line.match(/\}/g) ?? []).length;
    }
    if (fields.length) out.set(name, fields);
  }
  return out;
}

function kotlinDataClasses(path) {
  const full = join(root, path);
  if (!existsSync(full)) return new Map();
  const text = readFileSync(full, "utf8");
  const out = new Map();
  const re = /data class\s+(\w+)\s*\(/g;
  let m;
  while ((m = re.exec(text)) !== null) {
    const name = m[1];
    let depth = 1;
    let i = re.lastIndex;
    const start = i;
    while (i < text.length && depth > 0) {
      if (text[i] === "(") depth++;
      else if (text[i] === ")") depth--;
      i++;
    }
    const paramsText = text.slice(start, i - 1);
    const params = [];
    let part = "";
    let d = 0;
    const flush = () => {
      const pm = part.match(/(?:val|var)\s+(\w+)|^\s*(\w+)\s*:/);
      const hit = pm && (pm[1] || pm[2]);
      if (hit) params.push(hit);
      part = "";
    };
    for (const ch of paramsText) {
      if (ch === "(" || ch === "[" || ch === "{") d++;
      if (ch === ")" || ch === "]" || ch === "}") d--;
      if (ch === "," && d === 0) flush();
      else part += ch;
    }
    flush();
    out.set(name, params);
  }
  return out;
}

let drift = 0;
for (const [tsPath, ktPath] of PAIRS) {
  const ts = tsInterfaces(tsPath);
  const kt = kotlinDataClasses(ktPath);
  for (const [name, fields] of ts) {
    if (SKIP_CLASS.has(name)) continue;
    const ktFields = kt.get(name);
    if (!ktFields) {
      console.log(`MISSING CLASS  ${name}  (${tsPath} -> ${ktPath})`);
      drift++;
      continue;
    }
    const ktSet = new Set(ktFields);
    const renames = FIELD_RENAME[name] ?? {};
    for (const f of fields) {
      const expected = renames[f] ?? f;
      if (!ktSet.has(expected)) {
        console.log(`MISSING FIELD  ${name}.${f}  (expected Kotlin ${expected})`);
        drift++;
      }
    }
    const tsSet = new Set(fields.map((f) => renames[f] ?? f));
    const extraOk = new Set(EXTRA_OK[name] ?? []);
    for (const f of ktFields) {
      if (!tsSet.has(f) && !extraOk.has(f)) {
        console.log(`EXTRA FIELD    ${name}.${f}  (in Kotlin, not in ${tsPath})`);
        drift++;
      }
    }
  }
}

if (drift > 0) {
  console.log(`\n${drift} drift item(s). Update the Kotlin contracts, then run the Android unit tests.`);
  process.exit(1);
}
console.log("Android contracts match the TypeScript contracts.");
