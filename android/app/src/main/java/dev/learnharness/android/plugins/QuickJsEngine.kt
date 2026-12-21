package dev.learnharness.android.plugins

import java.io.File

/**
 * Embedded QuickJS sandbox for plugin backends (PR-9).
 *
 * [eval] runs JavaScript in a fresh QuickJS runtime. The only host API is the
 * sandboxed filesystem and hashing bridge installed by the native engine:
 * `__lhFsRead`, `__lhFsWrite`, `__lhFsExists`, `__lhFsDelete`, `__lhSha256Hex`
 * and `__lhRandomUUID`. They are confined to the root set by
 * [configureSandbox]; the script cannot read sessions, settings or the network,
 * and it cannot reach Android classes. Bridges to other host services arrive
 * in later slices, each with its own capability decision.
 *
 * [eval] returns the script result converted to a string, or `null` when the
 * script throws (syntax error, reference error, uncaught exception). It throws
 * nothing for JavaScript errors; there is no `@Throws`.
 *
 * The native runtime and context are created and freed per call, so calls
 * share no state and may run on different threads.
 */
object QuickJsEngine {
    init {
        System.loadLibrary("quickjs")
    }

    /**
     * Points the sandboxed filesystem bridge at [root] for later [eval] calls.
     * Paths a script passes to the `__lhFs*` globals are resolved inside it.
     */
    fun configureSandbox(root: File) {
        PluginFsHost.configure(root)
    }

    /**
     * Evaluates [source] as a global script and returns its result as a string,
     * or `null` if evaluation throws.
     */
    external fun eval(source: String): String?

    /** Version of the embedded QuickJS-NG engine, for example `"0.18.0"`. */
    external fun nativeVersion(): String
}
