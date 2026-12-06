package com.xiufeigo.opencodeshell.web.host

sealed class RuneDiagnostic {
    data class Present(val atMs: Long) : RuneDiagnostic()
    data class Stage(val name: String, val atMs: Long) : RuneDiagnostic()
    data class PageError(val name: String, val message: String) : RuneDiagnostic()

    companion object {
        const val PRESENT = "runepresent"
        const val MAX_NAME_LENGTH = 64
        const val MAX_MESSAGE_LENGTH = 200
        const val MAX_AT_MS = 86_400_000L * 30

        private val NAME = Regex("^[A-Za-z][A-Za-z0-9._-]{0,63}$")

        fun parse(raw: String): RuneDiagnostic? = try {
            val items = JsonSubset(raw).parseArray()
            if (items.size != 1) null else fromFields(items[0])
        } catch (_: IllegalArgumentException) {
            null
        }

        private fun fromFields(value: Any?): RuneDiagnostic? {
            val fields = value as? Map<*, *> ?: return null
            val kind = fields["kind"] as? String ?: return null
            return when (kind) {
                "present" -> {
                    if (fields.keys != setOf("kind", "atMs")) return null
                    Present(atMs(fields["atMs"]))
                }
                "stage" -> {
                    if (fields.keys != setOf("kind", "name", "atMs")) return null
                    Stage(name(fields["name"]), atMs(fields["atMs"]))
                }
                "error" -> {
                    if (fields.keys != setOf("kind", "name", "message")) return null
                    PageError(name(fields["name"]), message(fields["message"]))
                }
                else -> null
            }
        }

        private fun atMs(value: Any?): Long {
            val at = value as? Long ?: throw IllegalArgumentException("atMs")
            if (at !in 0..MAX_AT_MS) throw IllegalArgumentException("atMs range")
            return at
        }

        private fun name(value: Any?): String {
            val text = value as? String ?: throw IllegalArgumentException("name")
            if (text.length > MAX_NAME_LENGTH || !NAME.matches(text)) throw IllegalArgumentException("name")
            return text
        }

        private fun message(value: Any?): String {
            val text = value as? String ?: throw IllegalArgumentException("message")
            if (text.length > MAX_MESSAGE_LENGTH) throw IllegalArgumentException("message")
            if (text.any { it.code < 0x20 || it.code == 0x7F }) throw IllegalArgumentException("message")
            return text
        }
    }
}

private class JsonSubset(private val raw: String) {
    private var index = 0

    fun parseArray(): List<Any?> {
        skip()
        expect('[')
        skip()
        val items = mutableListOf<Any?>()
        if (peek() != ']') {
            items += parseValue()
            skip()
            while (peek() == ',') {
                index++
                skip()
                items += parseValue()
                skip()
            }
        }
        expect(']')
        skip()
        if (index != raw.length) throw IllegalArgumentException("trailing")
        return items
    }

    private fun parseValue(): Any {
        skip()
        return when (peek()) {
            '{' -> parseObject()
            else -> throw IllegalArgumentException("value")
        }
    }

    private fun parseObject(): Map<String, Any> {
        expect('{')
        skip()
        val fields = linkedMapOf<String, Any>()
        if (peek() != '}') {
            parseField(fields)
            skip()
            while (peek() == ',') {
                index++
                skip()
                parseField(fields)
                skip()
            }
        }
        expect('}')
        return fields
    }

    private fun parseField(fields: MutableMap<String, Any>) {
        val key = parseString()
        skip()
        expect(':')
        fields[key] = parseScalar()
    }

    private fun parseScalar(): Any {
        skip()
        return when (peek()) {
            '"' -> parseString()
            in '0'..'9', '-' -> parseLong()
            else -> throw IllegalArgumentException("scalar")
        }
    }

    private fun parseLong(): Long {
        val start = index
        if (peek() == '-') index++
        if (index >= raw.length || raw[index] !in '0'..'9') throw IllegalArgumentException("number")
        if (raw[index] == '0' && index + 1 < raw.length && raw[index + 1] in '0'..'9') {
            throw IllegalArgumentException("number")
        }
        while (index < raw.length && raw[index] in '0'..'9') index++
        if (index < raw.length && raw[index] in listOf('.', 'e', 'E')) throw IllegalArgumentException("number")
        return raw.substring(start, index).toLong()
    }

    private fun parseString(): String {
        expect('"')
        val out = StringBuilder()
        while (index < raw.length) {
            val ch = raw[index++]
            when (ch) {
                '"' -> return out.toString()
                '\\' -> out.append(escape())
                else -> {
                    if (ch.code < 0x20) throw IllegalArgumentException("string")
                    out.append(ch)
                }
            }
        }
        throw IllegalArgumentException("string")
    }

    private fun escape(): Char {
        if (index >= raw.length) throw IllegalArgumentException("escape")
        return when (val ch = raw[index++]) {
            '"', '\\', '/' -> ch
            'b' -> '\b'
            'f' -> '\u000C'
            'n' -> '\n'
            'r' -> '\r'
            't' -> '\t'
            'u' -> {
                if (index + 4 > raw.length) throw IllegalArgumentException("unicode")
                val hex = raw.substring(index, index + 4)
                index += 4
                hex.toInt(16).toChar()
            }
            else -> throw IllegalArgumentException("escape")
        }
    }

    private fun skip() {
        while (index < raw.length && raw[index].isWhitespace()) index++
    }

    private fun peek(): Char = if (index < raw.length) raw[index] else throw IllegalArgumentException("eof")

    private fun expect(ch: Char) {
        if (peek() != ch) throw IllegalArgumentException("expected $ch")
        index++
    }
}
