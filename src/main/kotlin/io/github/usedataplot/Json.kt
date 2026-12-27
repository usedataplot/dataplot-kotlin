package io.github.usedataplot

import java.math.BigDecimal
import java.math.BigInteger
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import org.json.JSONTokener

/**
 * JSON as plain values: `null`, `Boolean`, `Long`, `Double`, `String`, `List` and `Map`. Android
 * has a reader, but its writer differs from one version to the next.
 */
internal object Json {
    /** Deeper than the server accepts, and an end for a map that holds itself. */
    private const val DEEPEST = 16

    /** What has no meaning as JSON, such as a view. */
    private object Unsupported

    /** A copy that later changes do not reach. [onDrop] is told which values cannot be sent. */
    fun copy(values: Map<*, *>, onDrop: (String) -> Unit = {}): Map<String, Any?> =
        copy(values, depth = 1, onDrop)

    private fun copy(values: Map<*, *>, depth: Int, onDrop: (String) -> Unit): Map<String, Any?> =
        buildMap {
            for ((key, value) in values) {
                val copy = copyValue(value, depth, onDrop)
                if (copy === Unsupported) onDrop(key.toString()) else put(key.toString(), copy)
            }
        }

    private fun copyValue(value: Any?, depth: Int, onDrop: (String) -> Unit): Any? =
        when (value) {
            null,
            is Boolean,
            is String -> value
            is Byte,
            is Short,
            is Int,
            is Long -> value.toLong()
            is Float -> value.toString().toDouble().takeIf { it.isFinite() }
            is Double -> value.takeIf { it.isFinite() }
            is BigDecimal,
            is BigInteger -> value.toDouble().takeIf { it.isFinite() }
            is Enum<*> -> value.name
            is Date -> timestamp(value.time)
            is Map<*, *> -> if (depth < DEEPEST) copy(value, depth + 1, onDrop) else Unsupported
            is Iterable<*> -> copyList(value, depth, onDrop)
            is Array<*> -> copyList(value.asList(), depth, onDrop)
            else -> if (isText(value)) value.toString() else Unsupported
        }

    private fun copyList(values: Iterable<*>, depth: Int, onDrop: (String) -> Unit): Any =
        if (depth >= DEEPEST) Unsupported
        else values.map { copyValue(it, depth + 1, onDrop) }.filter { it !== Unsupported }

    /** By name, as older phones do not have `java.time`. Its dates and times read as ISO 8601. */
    private fun isText(value: Any): Boolean =
        value is CharSequence ||
            value is Char ||
            value is java.util.UUID ||
            value is java.net.URI ||
            value is java.net.URL ||
            value is android.net.Uri ||
            value.javaClass.name.startsWith("java.time.")

    fun write(value: Any?): String = StringBuilder().also { write(value, it) }.toString()

    private fun write(value: Any?, to: StringBuilder) {
        when (value) {
            is String -> writeText(value, to)
            is Map<*, *> -> {
                to.append('{')
                value.entries.forEachIndexed { index, (key, child) ->
                    if (index > 0) to.append(',')
                    writeText(key.toString(), to)
                    to.append(':')
                    write(child, to)
                }
                to.append('}')
            }
            is List<*> -> {
                to.append('[')
                value.forEachIndexed { index, child ->
                    if (index > 0) to.append(',')
                    write(child, to)
                }
                to.append(']')
            }
            else -> to.append(value)
        }
    }

    private fun writeText(text: String, to: StringBuilder) {
        to.append('"')
        for ((index, char) in text.withIndex()) {
            when {
                char == '"' || char == '\\' -> to.append('\\').append(char)
                char == '\n' -> to.append("\\n")
                // Half of an emoji that was cut in two cannot be written as UTF-8.
                char < ' ' || isBrokenPair(text, index) ->
                    to.append("\\u").append(char.code.toString(16).padStart(4, '0'))
                else -> to.append(char)
            }
        }
        to.append('"')
    }

    private fun isBrokenPair(text: String, index: Int): Boolean {
        val char = text[index]
        return char.isHighSurrogate() && text.getOrNull(index + 1)?.isLowSurrogate() != true ||
            char.isLowSurrogate() && text.getOrNull(index - 1)?.isHighSurrogate() != true
    }

    /** Null for what is not JSON. */
    fun read(text: String): Any? =
        try {
            plain(JSONTokener(text).nextValue())
        } catch (_: JSONException) {
            null
        }

    private fun plain(value: Any?): Any? =
        when (value) {
            is JSONObject ->
                buildMap {
                    for (key in value.keys()) put(key, plain(value.get(key)))
                }
            is JSONArray -> List(value.length()) { plain(value.get(it)) }
            is Int -> value.toLong()
            is BigDecimal -> value.toDouble()
            JSONObject.NULL -> null
            else -> value
        }
}

/** RFC 3339 in UTC, with milliseconds. */
internal fun timestamp(time: Long): String =
    SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.US)
        .apply { timeZone = TimeZone.getTimeZone("UTC") }
        .format(Date(time))
