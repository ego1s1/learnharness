/**
 * Host bridge contract for the PR-0 JS-runtime prototypes.
 *
 * Every candidate runtime (nodejs-mobile, QuickJS, Hermes, J2V8, WebView)
 * must expose exactly this surface to the bundled agent code. The prototype
 * implements it in Kotlin on the Android side and adapts it to whatever the
 * runtime provides natively (nodejs-mobile provides most of it already).
 *
 * This file is a contract, not an implementation. It is intentionally
 * runtime-agnostic: no DOM, no Node types, only the shapes the fixed
 * scenario needs.
 */

/** One streaming HTTP response. The async body iterable is the point: SSE
 *  token streaming must not wait for the full response. */
export interface HostResponse {
	readonly status: number;
	readonly headers: Readonly<Record<string, string>>;
	readonly body: AsyncIterable<Uint8Array>;
}

export interface HostFetchInit {
	method?: string;
	headers?: Record<string, string>;
	body?: string | Uint8Array;
	signal?: HostAbortSignal;
}

/** The subset of AbortSignal the agent uses to cancel a stream. */
export interface HostAbortSignal {
	readonly aborted: boolean;
	addEventListener(type: "abort", listener: () => void): void;
	removeEventListener(type: "abort", listener: () => void): void;
}

/** Randomness and hashing. Covers what the app's core and custom-provider
 *  paths use today: randomUUID, random bytes, SHA-256 and HMAC. */
export interface HostCrypto {
	randomUUID(): string;
	getRandomValues<T extends ArrayBufferView>(array: T): T;
	digest(algorithm: "SHA-256", data: Uint8Array): Promise<Uint8Array>;
	hmac(algorithm: "SHA-256", key: Uint8Array, data: Uint8Array): Promise<Uint8Array>;
}

/** Chat persistence. Text JSON in, text JSON out, so the same contract works
 *  over Room, SQLite or the desktop file store. */
export interface HostStore {
	readChat(id: string): Promise<string | null>;
	writeChat(id: string, recordJson: string): Promise<void>;
	deleteChat(id: string): Promise<void>;
}

/** Timers the runtime may not provide natively (QuickJS, bare V8). */
export interface HostTimers {
	setTimeout(callback: () => void, ms: number): number;
	clearTimeout(id: number): void;
	setInterval(callback: () => void, ms: number): number;
	clearInterval(id: number): void;
	now(): number;
}

export type LogLevel = "debug" | "info" | "warn" | "error";

export interface HostLog {
	log(level: LogLevel, message: string, fields?: Record<string, unknown>): void;
}

/** The one object injected into the JS context. */
export interface HostBridge {
	readonly fetch: (url: string, init?: HostFetchInit) => Promise<HostResponse>;
	readonly crypto: HostCrypto;
	readonly store: HostStore;
	readonly timers: HostTimers;
	readonly log: HostLog;
}

export type CandidateId = "nodejs-mobile" | "quickjs" | "hermes" | "j2v8" | "webview";

/** What the results template records for one candidate. */
export interface RuntimeCandidate {
	readonly id: CandidateId;
	/** Engine and version actually linked, e.g. "node v24.23.0" or "QuickJS-NG 0.15.0". */
	readonly engine: string;
	/** ECMAScript level the runtime claims, e.g. "ES2023". */
	readonly ecmaScript: string;
	/** Whether Node builtins exist natively or come from the bridge. */
	readonly nodeBuiltins: boolean;
	/** Measured APK size delta in bytes. Filled in on device, never estimated here. */
	readonly apkSizeDeltaBytes?: number;
	createBridge(): Promise<HostBridge>;
}

export type CheckpointId = "C1" | "C2" | "C3" | "C4" | "C5" | "C6";

export interface ScenarioResult {
	readonly candidate: CandidateId;
	readonly checkpoints: Readonly<Record<CheckpointId, boolean>>;
	/** Free-form failure notes, one per failed checkpoint. */
	readonly failures: readonly string[];
	/** Measured timings in milliseconds, keyed by measurement id (M1..M10). */
	readonly measurements: Readonly<Record<string, number>>;
}

export interface ScenarioRunner {
	runScenario(bridge: HostBridge, fixture: string): Promise<ScenarioResult>;
}
