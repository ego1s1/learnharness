package dev.learnharness.android.plugins

/**
 * Embedded QuickJS sandbox for plugin backends (PR-9, first slice).
 *
 * This is a backend stub: [eval] runs plain JavaScript in a fresh QuickJS
 * runtime with **no host API exposed**. The script cannot read sessions,
 * settings, files or the network, and it cannot reach Android classes. Bridges
 * to host services arrive in later slices, each with its own capability
 * decision.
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
     * Evaluates [source] as a global script and returns its result as a string,
     * or `null` if evaluation throws.
     */
    external fun eval(source: String): String?

    /** Version of the embedded QuickJS-NG engine, for example `"0.18.0"`. */
    external fun nativeVersion(): String
}
