/*
 * JNI bridge between QuickJsEngine.kt and the embedded QuickJS-NG engine.
 *
 * This is the first PR-9 slice: the engine compiles and evaluates plain
 * JavaScript, but no host API is exposed to the sandbox yet. There is no
 * session data, filesystem, network, settings or Android class access. The
 * whole surface is eval(source), which returns the script result as a string
 * or null when the script throws, plus nativeVersion().
 *
 * Each eval creates and frees its own JSRuntime/JSContext, so calls share no
 * state and may run on different threads. No logging happens here, and no
 * value is treated as secret.
 */
#include <jni.h>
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

    value = JS_Eval(context, code, code_len, LH_JS_FILENAME,
                    JS_EVAL_TYPE_GLOBAL);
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
