package learnharness.providers.json

/**
 * Minimal JSON tree for the provider wire format.
 *
 * The module deliberately carries no serialization plugin: provider payloads
 * are read field-by-field and unknown fields must be ignored, so a tree is a
 * better fit than generated codecs. Values keep the exact source text for
 * numbers ([Num.raw]) so an id or timestamp round-trips unchanged.
 */
sealed interface JsonValue {
    data class Obj(val fields: Map<String, JsonValue>) : JsonValue
    data class Arr(val items: List<JsonValue>) : JsonValue
    data class Str(val value: String) : JsonValue
    data class Num(val raw: String) : JsonValue
    data class Bool(val value: Boolean) : JsonValue
    data object Null : JsonValue

    companion object {
        fun of(value: String): JsonValue = Str(value)
        fun of(value: Long): JsonValue = Num(value.toString())
        fun of(value: Double): JsonValue = Num(value.toString())
        fun of(value: Boolean): JsonValue = Bool(value)
    }
}

/** Field lookup on an object (or null); null on any other node. */
operator fun JsonValue?.get(key: String): JsonValue? = (this as? JsonValue.Obj)?.fields?.get(key)

fun JsonValue?.asString(): String? = (this as? JsonValue.Str)?.value

fun JsonValue?.asLong(): Long? = (this as? JsonValue.Num)?.raw?.toLongOrNull()

fun JsonValue?.asDouble(): Double? = (this as? JsonValue.Num)?.raw?.toDoubleOrNull()

fun JsonValue?.asBoolean(): Boolean? = (this as? JsonValue.Bool)?.value

fun JsonValue?.asObject(): Map<String, JsonValue>? = (this as? JsonValue.Obj)?.fields

fun JsonValue?.asArray(): List<JsonValue>? = (this as? JsonValue.Arr)?.items

/** Thrown by [parseJson]; [offset] is the 0-based position in the source. */
class JsonParseException(message: String, val offset: Int = -1) :
    Exception(if (offset >= 0) "$message at offset $offset" else message)

/** Parse one complete JSON document. Trailing non-whitespace is an error. */
fun parseJson(text: String): JsonValue = JsonReader(text).parse()

private class JsonReader(private val text: String) {
    private var pos = 0

    fun parse(): JsonValue {
        skipWhitespace()
        val value = readValue()
        skipWhitespace()
        if (pos != text.length) fail("trailing characters")
        return value
    }

    private fun readValue(): JsonValue {
        if (pos >= text.length) fail("unexpected end of input")
        return when (val c = text[pos]) {
            '{' -> readObject()
            '[' -> readArray()
            '"' -> JsonValue.Str(readString())
            't' -> {
                expectWord("true")
                JsonValue.Bool(true)
            }
            'f' -> {
                expectWord("false")
                JsonValue.Bool(false)
            }
            'n' -> {
                expectWord("null")
                JsonValue.Null
            }
            else -> if (c == '-' || c.isDigit()) readNumber() else fail("unexpected character '$c'")
        }
    }

    private fun readObject(): JsonValue.Obj {
        expect('{')
        val fields = LinkedHashMap<String, JsonValue>()
        skipWhitespace()
        if (peek() == '}') {
            pos++
            return JsonValue.Obj(fields)
        }
        while (true) {
            skipWhitespace()
            if (peek() != '"') fail("expected object key")
            val key = readString()
            skipWhitespace()
            expect(':')
            skipWhitespace()
            fields[key] = readValue()
            skipWhitespace()
            when (peek()) {
                ',' -> pos++
                '}' -> {
                    pos++
                    return JsonValue.Obj(fields)
                }
                else -> fail("expected ',' or '}'")
            }
        }
    }

    private fun readArray(): JsonValue.Arr {
        expect('[')
        val items = ArrayList<JsonValue>()
        skipWhitespace()
        if (peek() == ']') {
            pos++
            return JsonValue.Arr(items)
        }
        while (true) {
            skipWhitespace()
            items += readValue()
            skipWhitespace()
            when (peek()) {
                ',' -> pos++
                ']' -> {
                    pos++
                    return JsonValue.Arr(items)
                }
                else -> fail("expected ',' or ']'")
            }
        }
    }

    private fun readString(): String {
        expect('"')
        val out = StringBuilder()
        while (true) {
            if (pos >= text.length) fail("unterminated string")
            when (val c = text[pos++]) {
                '"' -> return out.toString()
                '\\' -> {
                    if (pos >= text.length) fail("unterminated escape")
                    when (val esc = text[pos++]) {
                        '"', '\\', '/' -> out.append(esc)
                        'b' -> out.append('\b')
                        'f' -> out.append('\u000C')
                        'n' -> out.append('\n')
                        'r' -> out.append('\r')
                        't' -> out.append('\t')
                        'u' -> {
                            if (pos + 4 > text.length) fail("truncated \\u escape")
                            val hex = text.substring(pos, pos + 4)
                            val code = hex.toIntOrNull(16) ?: fail("bad \\u escape '$hex'")
                            out.append(code.toChar())
                            pos += 4
                        }
                        else -> fail("bad escape '\\$esc'")
                    }
                }
                else -> {
                    if (c < ' ') fail("control character in string")
                    out.append(c)
                }
            }
        }
    }

    private fun readNumber(): JsonValue.Num {
        val start = pos
        if (peek() == '-') pos++
        if (peek() == '0') {
            pos++
        } else if (peek()?.isDigit() == true) {
            while (peek()?.isDigit() == true) pos++
        } else {
            fail("expected digit")
        }
        if (peek() == '.') {
            pos++
            if (peek()?.isDigit() != true) fail("expected digit after '.'")
            while (peek()?.isDigit() == true) pos++
        }
        if (peek() == 'e' || peek() == 'E') {
            pos++
            if (peek() == '+' || peek() == '-') pos++
            if (peek()?.isDigit() != true) fail("expected digit in exponent")
            while (peek()?.isDigit() == true) pos++
        }
        return JsonValue.Num(text.substring(start, pos))
    }

    private fun expect(c: Char) {
        if (peek() != c) fail("expected '$c'")
        pos++
    }

    private fun expectWord(word: String) {
        if (!text.startsWith(word, pos)) fail("expected '$word'")
        pos += word.length
    }

    private fun peek(): Char? = if (pos < text.length) text[pos] else null

    private fun skipWhitespace() {
        while (pos < text.length && text[pos].let { it == ' ' || it == '\t' || it == '\n' || it == '\r' }) pos++
    }

    private fun fail(message: String): Nothing = throw JsonParseException(message, pos)
}

fun JsonValue.toJson(): String = StringBuilder().also { writeTo(it) }.toString()

private fun JsonValue.writeTo(out: StringBuilder) {
    when (this) {
        is JsonValue.Obj -> {
            out.append('{')
            var first = true
            for ((key, value) in fields) {
                if (!first) out.append(',')
                first = false
                writeJsonString(key, out)
                out.append(':')
                value.writeTo(out)
            }
            out.append('}')
        }
        is JsonValue.Arr -> {
            out.append('[')
            items.forEachIndexed { index, item ->
                if (index > 0) out.append(',')
                item.writeTo(out)
            }
            out.append(']')
        }
        is JsonValue.Str -> writeJsonString(value, out)
        is JsonValue.Num -> out.append(raw)
        is JsonValue.Bool -> out.append(if (value) "true" else "false")
        JsonValue.Null -> out.append("null")
    }
}

private fun writeJsonString(value: String, out: StringBuilder) {
    out.append('"')
    for (c in value) {
        when (c) {
            '"' -> out.append("\\\"")
            '\\' -> out.append("\\\\")
            '\b' -> out.append("\\b")
            '\u000C' -> out.append("\\f")
            '\n' -> out.append("\\n")
            '\r' -> out.append("\\r")
            '\t' -> out.append("\\t")
            else ->
                if (c < ' ') out.append("\\u").append(c.code.toString(16).padStart(4, '0'))
                else out.append(c)
        }
    }
    out.append('"')
}

/** Object builder that drops null entries (the common "optional field" idiom). */
fun jsonObject(vararg fields: Pair<String, JsonValue?>): JsonValue.Obj {
    val map = LinkedHashMap<String, JsonValue>()
    for ((key, value) in fields) if (value != null) map[key] = value
    return JsonValue.Obj(map)
}

fun jsonArray(items: List<JsonValue>): JsonValue.Arr = JsonValue.Arr(items)
