/*
 * Tiny QuickJS-NG entry point for the Android PR-0 spike.
 *
 * lh_eval(source) evaluates one JavaScript string in the global scope and
 * returns the result as a NUL-terminated UTF-8 string. The caller owns the
 * returned string and releases it with lh_free(). An uncaught exception is
 * returned as its string form ("SyntaxError: ...", "ReferenceError: ...").
 *
 * The runtime is process-global and single-threaded: call lh_eval from one
 * thread at a time.
 */
#include "quickjs.h"

#include <stdlib.h>
#include <string.h>

static JSRuntime *lh_rt;
static JSContext *lh_ctx;

static int lh_init(void) {
    if (lh_ctx)
        return 0;
    lh_rt = JS_NewRuntime();
    if (!lh_rt)
        return -1;
    lh_ctx = JS_NewContext(lh_rt);
    if (!lh_ctx) {
        JS_FreeRuntime(lh_rt);
        lh_rt = NULL;
        return -1;
    }
    return 0;
}

const char *lh_eval(const char *source) {
    if (!source)
        source = "";
    if (lh_init() != 0)
        return strdup("Error: could not create the QuickJS runtime");

    JSValue value = JS_Eval(lh_ctx, source, strlen(source), "<eval>",
                            JS_EVAL_TYPE_GLOBAL);
    const char *result;
    if (JS_IsException(value)) {
        JSValue exception = JS_GetException(lh_ctx);
        result = JS_ToCString(lh_ctx, exception);
        JS_FreeValue(lh_ctx, exception);
    } else {
        result = JS_ToCString(lh_ctx, value);
    }
    char *copy = strdup(result ? result : "");
    JS_FreeCString(lh_ctx, result);
    JS_FreeValue(lh_ctx, value);
    return copy;
}

void lh_free(const char *text) {
    free((void *)text);
}

const char *lh_version(void) {
    return JS_GetVersion();
}
