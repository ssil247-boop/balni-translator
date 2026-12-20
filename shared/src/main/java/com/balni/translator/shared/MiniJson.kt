package com.balni.translator.shared

/**
 * 아주 작은 JSON 파서 — 안드로이드 `org.json` 없이 폰·안경·단위 테스트가 같은 순수 Kotlin 코드를 쓰게 한다.
 * `Map<String, Any?>`, `List<Any?>`, `String`, `Double`, `Boolean`, `null` 로 돌려준다.
 * 표준 JSON 의 부분집합(문자열 이스케이프 `\" \\ \/ \b \f \n \r \t \uXXXX`, 지수 표기 숫자)을 지원한다.
 */
object MiniJson {

    fun parse(text: String): Any? {
        val p = Parser(text)
        p.skipWs()
        val value = p.readValue()
        p.skipWs()
        return value
    }

    @Suppress("UNCHECKED_CAST")
    fun parseObject(text: String): Map<String, Any?>? = parse(text) as? Map<String, Any?>

    @Suppress("UNCHECKED_CAST")
    fun parseArray(text: String): List<Any?>? = parse(text) as? List<Any?>

    /** 문자열 값 하나를 JSON 문자열 리터럴로 만든다. */
    fun quote(value: String): String {
        val sb = StringBuilder(value.length + 2)
        sb.append('"')
        for (c in value) {
            when (c) {
                '"' -> sb.append("\\\"")
                '\\' -> sb.append("\\\\")
                '\n' -> sb.append("\\n")
                '\r' -> sb.append("\\r")
                '\t' -> sb.append("\\t")
                '\b' -> sb.append("\\b")
                '\u000C' -> sb.append("\\f")
                else -> if (c < ' ') sb.append(String.format("\\u%04x", c.code)) else sb.append(c)
            }
        }
        sb.append('"')
        return sb.toString()
    }

    private class Parser(private val s: String) {
        private var i = 0

        fun skipWs() {
            while (i < s.length && (s[i] == ' ' || s[i] == '\n' || s[i] == '\r' || s[i] == '\t')) i++
        }

        fun readValue(): Any? {
            skipWs()
            if (i >= s.length) return null
            return when (s[i]) {
                '{' -> readObject()
                '[' -> readArray()
                '"' -> readString()
                't' -> { expect("true"); true }
                'f' -> { expect("false"); false }
                'n' -> { expect("null"); null }
                else -> readNumber()
            }
        }

        private fun expect(word: String) {
            if (s.startsWith(word, i)) i += word.length
            else throw IllegalArgumentException("JSON: '${s.substring(i, minOf(s.length, i + 8))}' 위치에서 '$word' 기대")
        }

        private fun readObject(): Map<String, Any?> {
            val map = LinkedHashMap<String, Any?>()
            i++ // {
            skipWs()
            if (i < s.length && s[i] == '}') { i++; return map }
            while (i < s.length) {
                skipWs()
                if (i < s.length && s[i] == '}') { i++; break }
                val key = readString()
                skipWs()
                if (i < s.length && s[i] == ':') i++
                val value = readValue()
                map[key] = value
                skipWs()
                if (i < s.length && s[i] == ',') { i++; continue }
                if (i < s.length && s[i] == '}') { i++; break }
            }
            return map
        }

        private fun readArray(): List<Any?> {
            val list = ArrayList<Any?>()
            i++ // [
            skipWs()
            if (i < s.length && s[i] == ']') { i++; return list }
            while (i < s.length) {
                val value = readValue()
                list.add(value)
                skipWs()
                if (i < s.length && s[i] == ',') { i++; continue }
                if (i < s.length && s[i] == ']') { i++; break }
            }
            return list
        }

        private fun readString(): String {
            if (i >= s.length || s[i] != '"') throw IllegalArgumentException("JSON 문자열 시작이 아님")
            i++
            val sb = StringBuilder()
            while (i < s.length) {
                val c = s[i]
                when {
                    c == '"' -> { i++; return sb.toString() }
                    c == '\\' -> {
                        i++
                        if (i >= s.length) break
                        when (val e = s[i]) {
                            '"' -> sb.append('"')
                            '\\' -> sb.append('\\')
                            '/' -> sb.append('/')
                            'b' -> sb.append('\b')
                            'f' -> sb.append('\u000C')
                            'n' -> sb.append('\n')
                            'r' -> sb.append('\r')
                            't' -> sb.append('\t')
                            'u' -> {
                                val hex = s.substring(i + 1, minOf(s.length, i + 5))
                                sb.append(hex.toInt(16).toChar())
                                i += 4
                            }
                            else -> sb.append(e)
                        }
                        i++
                    }
                    else -> { sb.append(c); i++ }
                }
            }
            return sb.toString()
        }

        private fun readNumber(): Double {
            val start = i
            while (i < s.length && (s[i].isDigit() || s[i] == '-' || s[i] == '+' || s[i] == '.' || s[i] == 'e' || s[i] == 'E')) i++
            val token = s.substring(start, i)
            return token.toDoubleOrNull() ?: 0.0
        }
    }
}

/** JSON 값 접근 도우미 — 없으면 null / 빈 문자열 */
fun Any?.asMap(): Map<String, Any?>? = this as? Map<String, Any?>

fun Any?.asList(): List<Any?> = (this as? List<Any?>) ?: emptyList()

fun Map<String, Any?>.str(key: String): String = when (val v = this[key]) {
    null -> ""
    is String -> v
    is Double -> if (v == v.toLong().toDouble()) v.toLong().toString() else v.toString()
    else -> v.toString()
}

fun Map<String, Any?>.num(key: String): Double = when (val v = this[key]) {
    is Double -> v
    is Number -> v.toDouble()
    is String -> v.toDoubleOrNull() ?: 0.0
    else -> 0.0
}

fun Map<String, Any?>.bool(key: String): Boolean = when (val v = this[key]) {
    is Boolean -> v
    is String -> v.equals("true", ignoreCase = true) || v == "1"
    is Double -> v != 0.0
    else -> false
}
