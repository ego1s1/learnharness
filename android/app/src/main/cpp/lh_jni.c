/*
 * JNI bridge between QuickJsEngine.kt and the embedded QuickJS-NG engine.
 *
 * The engine evaluates JavaScript in a fresh QuickJS runtime. The only host
 * surface is a sandboxed filesystem and hashing bridge: __lhFsRead,
 * __lhFsWrite, __lhFsExists, __lhFsDelete, __lhSha256Hex and __lhRandomUUID.
 * Each global forwards to a static method on
 * dev.learnharness.android.plugins.PluginFsHost, which confines paths to the
 * sandbox root configured from Kotlin. There is no session data, network,
 * settings or Android class access. eval(source) returns the script result as
 * a string or null when the script throws, and nativeVersion() reports the
 * engine version.
 *
 * Each eval creates and frees its own JSRuntime/JSContext, so calls share no
 * state and may run on different threads; the only shared state is the
 * immutable, mutex-guarded cache of host class and method IDs. No logging
 * happens here, and no value is treated as secret.
 */
#include <jni.h>
#include <pthread.h>
#include <stddef.h>
#include <stdint.h>
#include <stdlib.h>
#include <string.h>

#include "quickjs.h"

#define LH_JS_FILENAME "<quickjs>"
#define LH_REPLACEMENT_CHAR 0xFFFDu

/*
 * Copies a Java string into a NUL-terminated UTF-8 buffer and stores its byte
 * length in *out_len (a JS string may contain NUL, so JS_Eval gets the length).
 * Unpaired surrogates become U+FFFD. Returns NULL on allocation failure; the
 * caller frees the result with free().
 */
static char *lh_java_to_utf8(JNIEnv *env, jstring text, size_t *out_len)
{
    const jsize units = (*env)->GetStringLength(env, text);
    const jchar *chars = (*env)->GetStringChars(env, text, NULL);
    if (chars == NULL)
        return NULL;

    /* A UTF-16 unit expands to at most 3 UTF-8 bytes. */
    char *buffer = malloc((size_t)units * 3 + 1);
    if (buffer == NULL) {
        (*env)->ReleaseStringChars(env, text, chars);
        return NULL;
    }

    size_t length = 0;
    for (jsize i = 0; i < units; i++) {
        uint32_t code = chars[i];
        if (code >= 0xD800 && code <= 0xDBFF && i + 1 < units) {
            const uint32_t low = chars[i + 1];
            if (low >= 0xDC00 && low <= 0xDFFF) {
                code = 0x10000 + ((code - 0xD800) << 10) + (low - 0xDC00);
                i++;
            } else {
                code = LH_REPLACEMENT_CHAR;
            }
        } else if (code >= 0xD800 && code <= 0xDFFF) {
            code = LH_REPLACEMENT_CHAR;
        }

        if (code < 0x80) {
            buffer[length++] = (char)code;
        } else if (code < 0x800) {
            buffer[length++] = (char)(0xC0 | (code >> 6));
            buffer[length++] = (char)(0x80 | (code & 0x3F));
        } else if (code < 0x10000) {
            buffer[length++] = (char)(0xE0 | (code >> 12));
            buffer[length++] = (char)(0x80 | ((code >> 6) & 0x3F));
            buffer[length++] = (char)(0x80 | (code & 0x3F));
        } else {
            buffer[length++] = (char)(0xF0 | (code >> 18));
            buffer[length++] = (char)(0x80 | ((code >> 12) & 0x3F));
            buffer[length++] = (char)(0x80 | ((code >> 6) & 0x3F));
            buffer[length++] = (char)(0x80 | (code & 0x3F));
        }
    }
    buffer[length] = '\0';

    (*env)->ReleaseStringChars(env, text, chars);
    *out_len = length;
    return buffer;
}

/*
 * Decodes one UTF-8 code point. Invalid, truncated, overlong or surrogate
 * sequences yield U+FFFD and consume one byte, so the caller resynchronizes.
 */
static size_t lh_next_utf8(const unsigned char *text, size_t remaining,
                          uint32_t *out)
{
    const unsigned char first = text[0];
    uint32_t code;
    int extra;

    if (first < 0x80) {
        *out = first;
        return 1;
    }
    if ((first & 0xE0) == 0xC0) {
        code = first & 0x1F;
        extra = 1;
    } else if ((first & 0xF0) == 0xE0) {
        code = first & 0x0F;
        extra = 2;
    } else if ((first & 0xF8) == 0xF0) {
        code = first & 0x07;
        extra = 3;
    } else {
        *out = LH_REPLACEMENT_CHAR;
        return 1;
    }

    if (remaining <= (size_t)extra) {
        *out = LH_REPLACEMENT_CHAR;
        return 1;
    }
    for (int i = 1; i <= extra; i++) {
        if ((text[i] & 0xC0) != 0x80) {
            *out = LH_REPLACEMENT_CHAR;
            return 1;
        }
        code = (code << 6) | (text[i] & 0x3F);
    }
    if ((extra == 1 && code < 0x80) || (extra == 2 && code < 0x800) ||
        (extra == 3 && code < 0x10000) ||
        (code >= 0xD800 && code <= 0xDFFF) || code > 0x10FFFF) {
        *out = LH_REPLACEMENT_CHAR;
        return 1;
    }

    *out = code;
    return (size_t)extra + 1;
}

/*
 * Copies [bytes] bytes of UTF-8 into a new Java string. Invalid input becomes
 * U+FFFD. Returns NULL on allocation failure.
 */
static jstring lh_utf8_to_java(JNIEnv *env, const char *text, size_t bytes)
{
    const unsigned char *input = (const unsigned char *)text;
    /* Every byte yields at most one UTF-16 unit; a surrogate pair needs two
     * units for four bytes, so bytes + 1 is a safe bound. */
    jchar *units = malloc((bytes + 1) * sizeof(jchar));
    if (units == NULL)
        return NULL;

    size_t count = 0;
    size_t offset = 0;
    while (offset < bytes) {
        uint32_t code;
        offset += lh_next_utf8(input + offset, bytes - offset, &code);
        if (code <= 0xFFFF) {
            units[count++] = (jchar)code;
        } else {
            code -= 0x10000;
            units[count++] = (jchar)(0xD800 + (code >> 10));
            units[count++] = (jchar)(0xDC00 + (code & 0x3FF));
        }
    }

    jstring result = (*env)->NewString(env, units, (jsize)count);
    free(units);
    return result;
}

/*
 * Host bridge.
 *
 * The sandbox globals call back into static methods on
 * dev.learnharness.android.plugins.PluginFsHost. The class and method IDs are
 * resolved once and cached for the process lifetime; the cache is written
 * under a mutex and copied into each eval's per-context state, so concurrent
 * evals on different threads never race on it.
 */

#define LH_HOST_CLASS "dev/learnharness/android/plugins/PluginFsHost"

typedef struct LhHostMethods {
    JNIEnv *env; /* set per eval; the cached copy leaves it NULL */
    jclass host_class;
    jmethodID read;
    jmethodID write;
    jmethodID exists;
    jmethodID delete_path;
    jmethodID sha256_hex;
    jmethodID random_uuid;
} LhHostMethods;

static pthread_mutex_t lh_host_lock = PTHREAD_MUTEX_INITIALIZER;
static LhHostMethods lh_host_cache;
static int lh_host_ready = 0;

/* GetStaticMethodID that clears the exception it raises on a miss. */
static jmethodID lh_host_method(JNIEnv *env, jclass cls, const char *name,
                                const char *signature)
{
    jmethodID method = (*env)->GetStaticMethodID(env, cls, name, signature);
    if (method == NULL)
        (*env)->ExceptionClear(env);
    return method;
}

/*
 * Copies the cached host class and method IDs into *out. Resolves them on
 * first use. Returns 0 when the bridge is available, -1 otherwise.
 */
static int lh_host_acquire(JNIEnv *env, LhHostMethods *out)
{
    int ready;

    pthread_mutex_lock(&lh_host_lock);
    if (!lh_host_ready) {
        jclass local = (*env)->FindClass(env, LH_HOST_CLASS);
        if (local == NULL) {
            (*env)->ExceptionClear(env);
        } else {
            jclass global = (jclass)(*env)->NewGlobalRef(env, local);
            (*env)->DeleteLocalRef(env, local);
            if (global == NULL) {
                (*env)->ExceptionClear(env);
            } else {
                LhHostMethods methods = {0};
                methods.host_class = global;
                methods.read = lh_host_method(env, global, "read",
                    "(Ljava/lang/String;)Ljava/lang/String;");
                methods.write = lh_host_method(env, global, "write",
                    "(Ljava/lang/String;Ljava/lang/String;)Z");
                methods.exists = lh_host_method(env, global, "exists",
                    "(Ljava/lang/String;)Z");
                methods.delete_path = lh_host_method(env, global, "delete",
                    "(Ljava/lang/String;)Z");
                methods.sha256_hex = lh_host_method(env, global, "sha256Hex",
                    "(Ljava/lang/String;)Ljava/lang/String;");
                methods.random_uuid = lh_host_method(env, global, "randomUUID",
                    "()Ljava/lang/String;");
                if (methods.read == NULL || methods.write == NULL ||
                    methods.exists == NULL || methods.delete_path == NULL ||
                    methods.sha256_hex == NULL ||
                    methods.random_uuid == NULL) {
                    (*env)->DeleteGlobalRef(env, global);
                } else {
                    lh_host_cache = methods;
                    lh_host_ready = 1;
                }
            }
        }
    }
    ready = lh_host_ready;
    if (ready)
        *out = lh_host_cache;
    pthread_mutex_unlock(&lh_host_lock);
    return ready ? 0 : -1;
}

/*
 * Converts one JS argument to a local Java string reference. Returns NULL on
 * failure; *raised is 1 when a JS exception is pending (the value cannot be
 * stringified) and 0 for a Java allocation failure.
 */
static jstring lh_js_arg_to_java(JSContext *context, JNIEnv *env,
                                JSValueConst value, int *raised)
{
    size_t length = 0;
    const char *text = JS_ToCStringLen(context, &length, value);

    *raised = 0;
    if (text == NULL) {
        *raised = 1; /* JS_ToCStringLen leaves a JS exception pending. */
        return NULL;
    }
    jstring result = lh_utf8_to_java(env, text, length);
    JS_FreeCString(context, text);
    return result;
}

/*
 * Converts a Java string reference to a JS string (or JS_NULL for NULL). The
 * reference is consumed. A pending Java exception is cleared.
 */
static JSValue lh_java_to_js_string(JSContext *context, JNIEnv *env,
                                   jstring text)
{
    if (text == NULL)
        return JS_NULL;

    size_t length = 0;
    char *utf8 = lh_java_to_utf8(env, text, &length);
    (*env)->DeleteLocalRef(env, text);
    if ((*env)->ExceptionCheck(env)) {
        (*env)->ExceptionClear(env);
        free(utf8);
        return JS_NULL;
    }
    if (utf8 == NULL)
        return JS_NULL;

    JSValue value = JS_NewStringLen(context, utf8, length);
    free(utf8);
    return value;
}

/* __lhFsRead(path) -> string | null */
static JSValue lh_js_fs_read(JSContext *context, JSValueConst this_val,
                             int argc, JSValueConst *argv)
{
    (void)this_val;
    LhHostMethods *host = JS_GetContextOpaque(context);
    if (host == NULL || argc < 1)
        return JS_NULL;

    JNIEnv *env = host->env;
    int raised = 0;
    jstring path = lh_js_arg_to_java(context, env, argv[0], &raised);
    if (path == NULL)
        return raised ? JS_EXCEPTION : JS_NULL;

    jstring text = (jstring)(*env)->CallStaticObjectMethod(
        env, host->host_class, host->read, path);
    (*env)->DeleteLocalRef(env, path);
    if ((*env)->ExceptionCheck(env)) {
        (*env)->ExceptionClear(env);
        return JS_NULL;
    }
    return lh_java_to_js_string(context, env, text);
}

/* __lhFsWrite(path, text) -> boolean */
static JSValue lh_js_fs_write(JSContext *context, JSValueConst this_val,
                              int argc, JSValueConst *argv)
{
    (void)this_val;
    LhHostMethods *host = JS_GetContextOpaque(context);
    if (host == NULL || argc < 2)
        return JS_FALSE;

    JNIEnv *env = host->env;
    int raised = 0;
    jstring path = lh_js_arg_to_java(context, env, argv[0], &raised);
    if (path == NULL)
        return raised ? JS_EXCEPTION : JS_FALSE;
    jstring text = lh_js_arg_to_java(context, env, argv[1], &raised);
    if (text == NULL) {
        (*env)->DeleteLocalRef(env, path);
        return raised ? JS_EXCEPTION : JS_FALSE;
    }

    jboolean written = (*env)->CallStaticBooleanMethod(
        env, host->host_class, host->write, path, text);
    (*env)->DeleteLocalRef(env, path);
    (*env)->DeleteLocalRef(env, text);
    if ((*env)->ExceptionCheck(env)) {
        (*env)->ExceptionClear(env);
        return JS_FALSE;
    }
    return JS_NewBool(context, written != JNI_FALSE);
}

/* __lhFsExists(path) -> boolean */
static JSValue lh_js_fs_exists(JSContext *context, JSValueConst this_val,
                               int argc, JSValueConst *argv)
{
    (void)this_val;
    LhHostMethods *host = JS_GetContextOpaque(context);
    if (host == NULL || argc < 1)
        return JS_FALSE;

    JNIEnv *env = host->env;
    int raised = 0;
    jstring path = lh_js_arg_to_java(context, env, argv[0], &raised);
    if (path == NULL)
        return raised ? JS_EXCEPTION : JS_FALSE;

    jboolean found = (*env)->CallStaticBooleanMethod(
        env, host->host_class, host->exists, path);
    (*env)->DeleteLocalRef(env, path);
    if ((*env)->ExceptionCheck(env)) {
        (*env)->ExceptionClear(env);
        return JS_FALSE;
    }
    return JS_NewBool(context, found != JNI_FALSE);
}

/* __lhFsDelete(path) -> boolean */
static JSValue lh_js_fs_delete(JSContext *context, JSValueConst this_val,
                               int argc, JSValueConst *argv)
{
    (void)this_val;
    LhHostMethods *host = JS_GetContextOpaque(context);
    if (host == NULL || argc < 1)
        return JS_FALSE;

    JNIEnv *env = host->env;
    int raised = 0;
    jstring path = lh_js_arg_to_java(context, env, argv[0], &raised);
    if (path == NULL)
        return raised ? JS_EXCEPTION : JS_FALSE;

    jboolean deleted = (*env)->CallStaticBooleanMethod(
        env, host->host_class, host->delete_path, path);
    (*env)->DeleteLocalRef(env, path);
    if ((*env)->ExceptionCheck(env)) {
        (*env)->ExceptionClear(env);
        return JS_FALSE;
    }
    return JS_NewBool(context, deleted != JNI_FALSE);
}

/* __lhSha256Hex(text) -> string */
static JSValue lh_js_sha256_hex(JSContext *context, JSValueConst this_val,
                                int argc, JSValueConst *argv)
{
    (void)this_val;
    LhHostMethods *host = JS_GetContextOpaque(context);
    if (host == NULL || argc < 1)
        return JS_NULL;

    JNIEnv *env = host->env;
    int raised = 0;
    jstring text = lh_js_arg_to_java(context, env, argv[0], &raised);
    if (text == NULL)
        return raised ? JS_EXCEPTION : JS_NULL;

    jstring digest = (jstring)(*env)->CallStaticObjectMethod(
        env, host->host_class, host->sha256_hex, text);
    (*env)->DeleteLocalRef(env, text);
    if ((*env)->ExceptionCheck(env)) {
        (*env)->ExceptionClear(env);
        return JS_NULL;
    }
    return lh_java_to_js_string(context, env, digest);
}

/* __lhRandomUUID() -> string */
static JSValue lh_js_random_uuid(JSContext *context, JSValueConst this_val,
                                 int argc, JSValueConst *argv)
{
    (void)this_val;
    (void)argc;
    (void)argv;
    LhHostMethods *host = JS_GetContextOpaque(context);
    if (host == NULL)
        return JS_NULL;

    JNIEnv *env = host->env;
    jstring value = (jstring)(*env)->CallStaticObjectMethod(
        env, host->host_class, host->random_uuid);
    if ((*env)->ExceptionCheck(env)) {
        (*env)->ExceptionClear(env);
        return JS_NULL;
    }
    return lh_java_to_js_string(context, env, value);
}

/* Installs the six host globals on the global object of [context]. */
static void lh_install_host_globals(JSContext *context)
{
    JSValue global = JS_GetGlobalObject(context);

    JS_SetPropertyStr(context, global, "__lhFsRead",
        JS_NewCFunction(context, lh_js_fs_read, "__lhFsRead", 1));
    JS_SetPropertyStr(context, global, "__lhFsWrite",
        JS_NewCFunction(context, lh_js_fs_write, "__lhFsWrite", 2));
    JS_SetPropertyStr(context, global, "__lhFsExists",
        JS_NewCFunction(context, lh_js_fs_exists, "__lhFsExists", 1));
    JS_SetPropertyStr(context, global, "__lhFsDelete",
        JS_NewCFunction(context, lh_js_fs_delete, "__lhFsDelete", 1));
    JS_SetPropertyStr(context, global, "__lhSha256Hex",
        JS_NewCFunction(context, lh_js_sha256_hex, "__lhSha256Hex", 1));
    JS_SetPropertyStr(context, global, "__lhRandomUUID",
        JS_NewCFunction(context, lh_js_random_uuid, "__lhRandomUUID", 0));

    JS_FreeValue(context, global);
}

/*
 * Class dev.learnharness.android.plugins.QuickJsEngine
 * Method String eval(String source)
 *
 * Returns null when the script throws. JavaScript errors are not JVM
 * exceptions, so nothing is thrown across the boundary.
 */
JNIEXPORT jstring JNICALL
Java_dev_learnharness_android_plugins_QuickJsEngine_eval(JNIEnv *env,
                                                         jobject thiz,
                                                         jstring source)
{
    (void)thiz;

    jstring result = NULL;
    char *code = NULL;
    size_t code_len = 0;
    JSRuntime *runtime = NULL;
    JSContext *context = NULL;
    JSValue value = JS_UNDEFINED;
    const char *text = NULL;
    size_t text_len = 0;
    LhHostMethods host;

    if (source == NULL)
        return NULL;

    code = lh_java_to_utf8(env, source, &code_len);
    if (code == NULL)
        goto done;

    runtime = JS_NewRuntime();
    if (runtime == NULL)
        goto done;

    context = JS_NewContext(runtime);
    if (context == NULL)
        goto done;

    /* Without the host bridge the sandbox still evaluates plain JS; the
     * __lh* globals are simply absent (a script calling them throws). */
    if (lh_host_acquire(env, &host) == 0) {
        host.env = env;
        JS_SetContextOpaque(context, &host);
        lh_install_host_globals(context);
    }

    value = JS_Eval(context, code, code_len, LH_JS_FILENAME,
                    JS_EVAL_TYPE_GLOBAL);
    if (!JS_IsException(value)) {
        /* Pump microtasks so promise-wrapped host calls (plugin backends)
         * settle before teardown. Scripts publish their final value on
         * globalThis.__lhResult, which then wins over the eval result. */
        JSRuntime *jobs_runtime = runtime;
        for (int job_count = 0; job_count < 100000; job_count++) {
            if (JS_ExecutePendingJob(context, &jobs_runtime) <= 0) break;
        }
        JSValue global = JS_GetGlobalObject(context);
        JSValue carried = JS_GetPropertyStr(context, global, "__lhResult");
        if (!JS_IsUndefined(carried)) {
            JS_FreeValue(context, value);
            value = carried;
        } else {
            JS_FreeValue(context, carried);
        }
        JS_FreeValue(context, global);
    }
    if (JS_IsException(value)) {
        /* Clear the pending exception before the context is freed. */
        JSValue exception = JS_GetException(context);
        JS_FreeValue(context, exception);
        goto done;
    }

    text = JS_ToCStringLen(context, &text_len, value);
    if (text == NULL)
        goto done;

    result = lh_utf8_to_java(env, text, text_len);

done:
    if (text != NULL && context != NULL)
        JS_FreeCString(context, text);
    if (context != NULL) {
        JS_FreeValue(context, value);
        JS_FreeContext(context);
    }
    if (runtime != NULL)
        JS_FreeRuntime(runtime);
    free(code);
    return result;
}

/*
 * Class dev.learnharness.android.plugins.QuickJsEngine
 * Method String nativeVersion()
 */
JNIEXPORT jstring JNICALL
Java_dev_learnharness_android_plugins_QuickJsEngine_nativeVersion(JNIEnv *env,
                                                                  jobject thiz)
{
    (void)thiz;

    const char *version = JS_GetVersion();
    return (*env)->NewStringUTF(env, version != NULL ? version : "");
}
