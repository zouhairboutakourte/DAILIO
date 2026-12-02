package com.dailio.core

/**
 * Minimal JSON reader/writer for import profiles (core has no JSON library and gets none).
 * Values are Map<String,Any?>, List<Any?>, String, Long, Double, Boolean or null.
 * Strict on input (no trailing garbage, no NaN), stable on output (map keys sorted).
 */
object MiniJson {
    fun parse(text: String): Any? {
        val p = P(text)
        val v = p.value()
        p.ws()
        if (!p.end()) throw IllegalArgumentException("Trailing content in JSON")
        return v
    }

    fun write(v: Any?): String = StringBuilder().also { w(it, v) }.toString()

    private fun w(out: StringBuilder, v: Any?) {
        when (v) {
            null -> out.append("null")
            is Boolean -> out.append(if (v) "true" else "false")
            is Long -> out.append(v)
            is Int -> out.append(v)
            is Double -> {
                require(v.isFinite()) { "non-finite number" }
                out.append(if (v == Math.rint(v) && Math.abs(v) < 1e15) v.toLong().toString() else v.toString())
            }
            is String -> {
                out.append('"')
                for (c in v) when (c) {
                    '"' -> out.append("\\\""); '\\' -> out.append("\\\\")
                    '\n' -> out.append("\\n"); '\r' -> out.append("\\r"); '\t' -> out.append("\\t")
                    else -> if (c < ' ') out.append("\\u%04x".format(c.code)) else out.append(c)
                }
                out.append('"')
            }
            is Map<*, *> -> {
                out.append('{')
                var first = true
                for ((k, value) in v.entries.sortedBy { it.key.toString() }) {
                    if (!first) out.append(','); first = false
                    w(out, k.toString()); out.append(':'); w(out, value)
                }
                out.append('}')
            }
            is List<*> -> {
                out.append('[')
                v.forEachIndexed { i, e -> if (i > 0) out.append(','); w(out, e) }
                out.append(']')
            }
            else -> throw IllegalArgumentException("Unsupported JSON value: ${v.javaClass}")
        }
    }

    private class P(val s: String) {
        var i = 0
        fun end() = i >= s.length
        fun ws() { while (i < s.length && s[i] in " \t\r\n") i++ }
        private fun expect(c: Char) { if (end() || s[i] != c) throw IllegalArgumentException("Expected '$c' at $i"); i++ }
        fun value(): Any? {
            ws()
            if (end()) throw IllegalArgumentException("Unexpected end of JSON")
            return when (s[i]) {
                '{' -> { i++; obj() }
                '[' -> { i++; arr() }
                '"' -> str()
                't' -> lit("true", true)
                'f' -> lit("false", false)
                'n' -> lit("null", null)
                else -> num()
            }
        }
        private fun lit(w: String, v: Any?): Any? {
            if (!s.startsWith(w, i)) throw IllegalArgumentException("Bad literal at $i"); i += w.length; return v
        }
        private fun obj(): Map<String, Any?> {
            val m = LinkedHashMap<String, Any?>(); ws()
            if (!end() && s[i] == '}') { i++; return m }
            while (true) {
                ws(); val k = str(); ws(); expect(':'); m[k] = value(); ws()
                when { end() -> throw IllegalArgumentException("Unclosed object")
                    s[i] == ',' -> i++
                    s[i] == '}' -> { i++; return m }
                    else -> throw IllegalArgumentException("Bad object at $i") }
            }
        }
        private fun arr(): List<Any?> {
            val l = ArrayList<Any?>(); ws()
            if (!end() && s[i] == ']') { i++; return l }
            while (true) {
                l.add(value()); ws()
                when { end() -> throw IllegalArgumentException("Unclosed array")
                    s[i] == ',' -> i++
                    s[i] == ']' -> { i++; return l }
                    else -> throw IllegalArgumentException("Bad array at $i") }
            }
        }
        private fun str(): String {
            expect('"')
            val b = StringBuilder()
            while (true) {
                if (end()) throw IllegalArgumentException("Unclosed string")
                val c = s[i++]
                when (c) {
                    '"' -> return b.toString()
                    '\\' -> {
                        if (end()) throw IllegalArgumentException("Bad escape")
                        b.append(when (val e = s[i++]) {
                            '"' -> '"'; '\\' -> '\\'; '/' -> '/'; 'n' -> '\n'; 'r' -> '\r'; 't' -> '\t'; 'b' -> '\b'; 'f' -> ''
                            'u' -> { if (i + 4 > s.length) throw IllegalArgumentException("Bad unicode escape")
                                (s.substring(i, i + 4).toIntOrNull(16) ?: throw IllegalArgumentException("Bad unicode escape")).toChar().also { i += 4 } }
                            else -> throw IllegalArgumentException("Bad escape \\$e")
                        })
                    }
                    else -> b.append(c)
                }
            }
        }
        private fun num(): Any {
            val start = i
            if (!end() && s[i] == '-') i++
            while (!end() && s[i].isDigit()) i++
            var dbl = false
            if (!end() && s[i] == '.') { dbl = true; i++; while (!end() && s[i].isDigit()) i++ }
            if (!end() && s[i] in "eE") { dbl = true; i++; if (!end() && s[i] in "+-") i++; while (!end() && s[i].isDigit()) i++ }
            val t = s.substring(start, i)
            if (t.isEmpty() || t == "-") throw IllegalArgumentException("Bad number at $start")
            return if (dbl) t.toDouble() else (t.toLongOrNull() ?: t.toDouble())
        }
    }
}
