package dev.storeops.remote

/**
 * A small JSON reader and writer, so the wire format needs no library. Values are Map, List, String, Long, Double,
 * Boolean or null. Objects keep their key order. Enough for this demo's payloads, not a general parser: it rejects
 * what it does not understand instead of guessing.
 */
object Json {
    fun write(value: Any?): String = StringBuilder().also { put(it, value) }.toString()

    fun parse(text: String): Any? {
        val r = Reader(text)
        val v = r.value()
        r.skip()
        require(r.atEnd()) { "unexpected text after the JSON value at ${r.pos}" }
        return v
    }

    private fun put(
        out: StringBuilder,
        v: Any?,
    ) {
        when (v) {
            null -> out.append("null")
            is String -> quote(out, v)
            is Boolean -> out.append(v)
            is Int, is Long -> out.append(v.toString())
            is Double -> out.append(v.toString())
            is Map<*, *> -> {
                out.append('{')
                var first = true
                for ((k, x) in v) {
                    if (!first) out.append(',')
                    first = false
                    quote(out, k as String)
                    out.append(':')
                    put(out, x)
                }
                out.append('}')
            }
            is List<*> -> {
                out.append('[')
                v.forEachIndexed { i, x ->
                    if (i > 0) out.append(',')
                    put(out, x)
                }
                out.append(']')
            }
            else -> error("cannot write ${v::class.simpleName} as JSON")
        }
    }

    private fun quote(
        out: StringBuilder,
        s: String,
    ) {
        out.append('"')
        for (c in s) {
            when {
                c == '"' -> out.append("\\\"")
                c == '\\' -> out.append("\\\\")
                c == '\n' -> out.append("\\n")
                c == '\r' -> out.append("\\r")
                c == '\t' -> out.append("\\t")
                c < ' ' -> out.append("\\u").append(c.code.toString(16).padStart(4, '0'))
                else -> out.append(c)
            }
        }
        out.append('"')
    }

    private class Reader(
        private val s: String,
    ) {
        var pos = 0

        fun atEnd() = pos >= s.length

        fun skip() {
            while (pos < s.length && s[pos].isWhitespace()) pos++
        }

        fun value(): Any? {
            skip()
            require(pos < s.length) { "unexpected end of JSON" }
            return when (val c = s[pos]) {
                '{' -> obj()
                '[' -> arr()
                '"' -> str()
                't' -> word("true", true)
                'f' -> word("false", false)
                'n' -> word("null", null)
                else -> if (c == '-' || c.isDigit()) num() else error("unexpected '$c' at $pos")
            }
        }

        private fun word(
            w: String,
            v: Any?,
        ): Any? {
            require(s.startsWith(w, pos)) { "expected $w at $pos" }
            pos += w.length
            return v
        }

        private fun num(): Any {
            val start = pos
            if (s[pos] == '-') pos++
            while (pos < s.length && (s[pos].isDigit() || s[pos] in ".eE+-")) pos++
            val t = s.substring(start, pos)
            return t.toLongOrNull() ?: t.toDouble()
        }

        private fun str(): String {
            pos++ // opening quote
            val b = StringBuilder()
            while (true) {
                require(pos < s.length) { "unterminated string" }
                val c = s[pos++]
                when (c) {
                    '"' -> return b.toString()
                    '\\' -> {
                        when (val e = s[pos++]) {
                            '"' -> b.append('"')
                            '\\' -> b.append('\\')
                            '/' -> b.append('/')
                            'n' -> b.append('\n')
                            'r' -> b.append('\r')
                            't' -> b.append('\t')
                            'b' -> b.append('\b')
                            'f' -> b.append('\u000C')
                            'u' -> {
                                b.append(s.substring(pos, pos + 4).toInt(16).toChar())
                                pos += 4
                            }
                            else -> error("bad escape \\$e at $pos")
                        }
                    }
                    else -> b.append(c)
                }
            }
        }

        private fun arr(): List<Any?> {
            pos++
            val out = ArrayList<Any?>()
            skip()
            if (s.getOrNull(pos) == ']') {
                pos++
                return out
            }
            while (true) {
                out += value()
                skip()
                when (s.getOrNull(pos++)) {
                    ',' -> Unit
                    ']' -> return out
                    else -> error("expected , or ] at ${pos - 1}")
                }
            }
        }

        private fun obj(): Map<String, Any?> {
            pos++
            val out = LinkedHashMap<String, Any?>()
            skip()
            if (s.getOrNull(pos) == '}') {
                pos++
                return out
            }
            while (true) {
                skip()
                require(s.getOrNull(pos) == '"') { "expected a key at $pos" }
                val k = str()
                skip()
                require(s.getOrNull(pos++) == ':') { "expected : at ${pos - 1}" }
                out[k] = value()
                skip()
                when (s.getOrNull(pos++)) {
                    ',' -> Unit
                    '}' -> return out
                    else -> error("expected , or } at ${pos - 1}")
                }
            }
        }
    }
}
