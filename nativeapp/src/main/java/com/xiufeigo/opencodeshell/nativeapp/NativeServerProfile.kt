package com.xiufeigo.opencodeshell.nativeapp

import java.net.URI

/** One validated custom HTTP request header sent to an OpenCode server or fronting proxy. */
data class HeaderEntry(
    val name: String,
    val value: String,
)

/** Saved remote server connection profile passed between [PairingActivity] and [OpenCodeRuneActivity]. */
data class NativeServerProfile(
    val url: String,
    val username: String = DEFAULT_USERNAME,
    val password: String = "",
    val displayName: String = "",
    val headers: List<HeaderEntry> = emptyList(),
) {
    companion object {
        const val DEFAULT_USERNAME = "opencode"

        private val HEADER_NAME_REGEX = Regex("^[!#$%&'*+\\-.^_`|~0-9A-Za-z]+$")
        private val NEWLINE_REGEX = Regex("[\n\r\u000b\u000c\u0085\u2028\u2029]")
        private val WHITESPACE_OR_QUOTE_REGEX = Regex("[\\s\"'<>]")
        private val PROTECTED_HEADERS = setOf(
            "authorization",
            "proxy-authorization",
            "cookie",
            "host",
            "content-length",
            "transfer-encoding",
            "connection",
            "proxy-connection",
        )

        /** Normalizes a server address (`http`/`https`, no userinfo/query/fragment, no trailing slash). */
        fun normalizeServerUrl(raw: String?): String? {
            val text = raw?.trim().orEmpty()
            if (text.isEmpty() || WHITESPACE_OR_QUOTE_REGEX.containsMatchIn(text)) {
                return null
            }
            val lower = text.lowercase()
            if (lower.startsWith("javascript:") || lower.startsWith("data:") || lower.startsWith("file:") || lower.startsWith("blob:")) {
                return null
            }
            val hasHttpScheme = lower.startsWith("http://") || lower.startsWith("https://")
            if (text.contains("://") && !hasHttpScheme) {
                return null
            }
            val withScheme = if (hasHttpScheme) text else "http://$text"
            val uri = try {
                URI(withScheme)
            } catch (_: Exception) {
                return null
            }
            val scheme = uri.scheme?.lowercase() ?: return null
            val host = uri.host?.takeIf { it.isNotEmpty() } ?: return null
            if ((scheme != "http" && scheme != "https") ||
                !uri.rawUserInfo.isNullOrEmpty() ||
                uri.rawQuery != null ||
                uri.rawFragment != null
            ) {
                return null
            }
            val portPart = if (uri.port >= 0) ":${uri.port}" else ""
            val pathPart = uri.rawPath.orEmpty().trimEnd('/')
            return "$scheme://$host$portPart$pathPart"
        }

        /** Filters invalid, newline-bearing, or transport/auth-protected custom headers (last wins). */
        fun sanitizeHeaders(rows: List<HeaderEntry>): List<HeaderEntry> {
            val out = ArrayList<HeaderEntry>(rows.size)
            for (row in rows) {
                val name = row.name.trim()
                val lower = name.lowercase()
                if (!HEADER_NAME_REGEX.matches(name) ||
                    lower in PROTECTED_HEADERS ||
                    lower.startsWith("x-opencode-")
                ) {
                    continue
                }
                val value = row.value.trim()
                if (NEWLINE_REGEX.containsMatchIn(value)) {
                    continue
                }
                out.removeAll { it.name.equals(name, ignoreCase = true) }
                out.add(HeaderEntry(name, value))
            }
            return out
        }

        /** Serializes sanitized [headers] as a JSON array of `{"name":...,"value":...}` objects. */
        fun encodeHeadersJson(headers: List<HeaderEntry>): String {
            val clean = sanitizeHeaders(headers)
            if (clean.isEmpty()) return "[]"
            return buildString {
                append('[')
                clean.forEachIndexed { index, entry ->
                    if (index > 0) append(',')
                    append("{\"name\":")
                    appendJsonString(entry.name)
                    append(",\"value\":")
                    appendJsonString(entry.value)
                    append('}')
                }
                append(']')
            }
        }

        /** Parses a JSON array of header entries and returns its sanitized list. */
        fun parseHeadersJson(raw: String?): List<HeaderEntry> {
            if (raw.isNullOrBlank()) return emptyList()
            val arr = try {
                JsonReader(raw).parseValue() as? List<*> ?: return emptyList()
            } catch (_: Exception) {
                return emptyList()
            }
            val rows = arr.mapNotNull { item ->
                val map = item as? Map<*, *> ?: return@mapNotNull null
                val name = map["name"] as? String ?: return@mapNotNull null
                val value = map["value"] as? String ?: ""
                HeaderEntry(name, value)
            }
            return sanitizeHeaders(rows)
        }

        /** Parses a pairing completion JSON object into a normalized [NativeServerProfile]. */
        fun parseProfileJson(raw: String?): NativeServerProfile? {
            if (raw.isNullOrBlank()) return null
            val obj = try {
                JsonReader(raw).parseValue() as? Map<*, *> ?: return null
            } catch (_: Exception) {
                return null
            }
            val url = normalizeServerUrl(obj["url"] as? String) ?: return null
            val username = (obj["username"] as? String)?.trim()?.ifEmpty { DEFAULT_USERNAME } ?: DEFAULT_USERNAME
            val password = (obj["password"] as? String)?.trim().orEmpty()
            val displayName = (obj["name"] as? String)?.trim().orEmpty()
            val rawHeaders = (obj["headers"] as? List<*>)?.mapNotNull { item ->
                val map = item as? Map<*, *> ?: return@mapNotNull null
                val name = map["name"] as? String ?: return@mapNotNull null
                val value = map["value"] as? String ?: ""
                HeaderEntry(name, value)
            }.orEmpty()
            return NativeServerProfile(
                url = url,
                username = username,
                password = password,
                displayName = displayName,
                headers = sanitizeHeaders(rawHeaders),
            )
        }

        /** Serializes a list of [profiles] as JSON objects (for Rust sync and pairing UI), optionally marking [selectUrl]. */
        fun encodeProfilesJson(
            profiles: List<NativeServerProfile>,
            selectUrl: String? = null,
            includePasswords: Boolean = true,
        ): String {
            val wanted = normalizeServerUrl(selectUrl)
            if (profiles.isEmpty()) return "[]"
            return buildString {
                append('[')
                var wrote = false
                for (p in profiles) {
                    val normUrl = normalizeServerUrl(p.url) ?: continue
                    if (wrote) append(',')
                    wrote = true
                    append("{\"url\":")
                    appendJsonString(normUrl)
                    append(",\"username\":")
                    appendJsonString(p.username.trim().ifEmpty { DEFAULT_USERNAME })
                    append(",\"password\":")
                    appendJsonString(if (includePasswords) p.password.trim() else "")
                    append(",\"displayName\":")
                    appendJsonString(p.displayName.trim())
                    append(",\"name\":")
                    appendJsonString(p.displayName.trim())
                    append(",\"headers\":")
                    append(encodeHeadersJson(p.headers))
                    append(",\"hasPassword\":")
                    append(p.password.isNotEmpty())
                    append(",\"select\":")
                    append(wanted != null && wanted == normUrl)
                    append('}')
                }
                append(']')
            }
        }

        /** Parses a JSON array of saved server profiles into sanitized [NativeServerProfile] entries. */
        fun parseProfilesJson(raw: String?): List<NativeServerProfile> {
            if (raw.isNullOrBlank()) return emptyList()
            val arr = try {
                JsonReader(raw).parseValue() as? List<*> ?: return emptyList()
            } catch (_: Exception) {
                return emptyList()
            }
            val out = ArrayList<NativeServerProfile>(arr.size)
            for (item in arr) {
                val map = item as? Map<*, *> ?: continue
                val url = normalizeServerUrl(map["url"] as? String) ?: continue
                val username = (map["username"] as? String)?.trim()?.ifEmpty { DEFAULT_USERNAME } ?: DEFAULT_USERNAME
                val password = (map["password"] as? String)?.trim().orEmpty()
                val displayName = ((map["displayName"] as? String) ?: (map["name"] as? String))?.trim().orEmpty()
                val rawHeaders = (map["headers"] as? List<*>)?.mapNotNull { h ->
                    val hm = h as? Map<*, *> ?: return@mapNotNull null
                    val n = hm["name"] as? String ?: return@mapNotNull null
                    val v = hm["value"] as? String ?: ""
                    HeaderEntry(n, v)
                }.orEmpty()
                out.removeAll { it.url == url }
                out.add(NativeServerProfile(url, username, password, displayName, sanitizeHeaders(rawHeaders)))
            }
            return out
        }

        /** Escapes a Kotlin string as a quoted JSON literal. */
        fun quoteJsonString(value: String): String = buildString { appendJsonString(value) }

        private fun StringBuilder.appendJsonString(value: String) {
            append('"')
            for (ch in value) {
                when (ch) {
                    '"' -> append("\\\"")
                    '\\' -> append("\\\\")
                    '\b' -> append("\\b")
                    '\u000c' -> append("\\f")
                    '\n' -> append("\\n")
                    '\r' -> append("\\r")
                    '\t' -> append("\\t")
                    else -> {
                        if (ch.code < 0x20) {
                            append("\\u")
                            append(ch.code.toString(16).padStart(4, '0'))
                        } else {
                            append(ch)
                        }
                    }
                }
            }
            append('"')
        }
    }
}

internal class JsonReader(private val input: String) {
    private var pos = 0

    fun parseValue(): Any? {
        skipWs()
        if (pos >= input.length) throw IllegalArgumentException("Unexpected end of JSON")
        return when (val c = input[pos]) {
            '{' -> parseObject()
            '[' -> parseArray()
            '"' -> parseString()
            't' -> { expectLiteral("true"); true }
            'f' -> { expectLiteral("false"); false }
            'n' -> { expectLiteral("null"); null }
            '-', in '0'..'9' -> parseNumber()
            else -> throw IllegalArgumentException("Unexpected char '$c' at $pos")
        }
    }

    private fun parseObject(): Map<String, Any?> {
        pos++ // '{'
        val map = LinkedHashMap<String, Any?>()
        skipWs()
        if (pos < input.length && input[pos] == '}') {
            pos++
            return map
        }
        while (true) {
            skipWs()
            if (pos >= input.length || input[pos] != '"') {
                throw IllegalArgumentException("Expected key at $pos")
            }
            val key = parseString()
            skipWs()
            if (pos >= input.length || input[pos] != ':') {
                throw IllegalArgumentException("Expected ':' at $pos")
            }
            pos++
            map[key] = parseValue()
            skipWs()
            when {
                pos < input.length && input[pos] == ',' -> pos++
                pos < input.length && input[pos] == '}' -> {
                    pos++
                    return map
                }
                else -> throw IllegalArgumentException("Expected ',' or '}' at $pos")
            }
        }
    }

    private fun parseArray(): List<Any?> {
        pos++ // '['
        val list = ArrayList<Any?>()
        skipWs()
        if (pos < input.length && input[pos] == ']') {
            pos++
            return list
        }
        while (true) {
            list.add(parseValue())
            skipWs()
            when {
                pos < input.length && input[pos] == ',' -> pos++
                pos < input.length && input[pos] == ']' -> {
                    pos++
                    return list
                }
                else -> throw IllegalArgumentException("Expected ',' or ']' at $pos")
            }
        }
    }

    private fun parseString(): String {
        pos++ // '"'
        val out = StringBuilder()
        while (pos < input.length) {
            val c = input[pos++]
            when (c) {
                '"' -> return out.toString()
                '\\' -> {
                    if (pos >= input.length) throw IllegalArgumentException("Unterminated escape")
                    when (val esc = input[pos++]) {
                        '"', '\\', '/' -> out.append(esc)
                        'b' -> out.append('\b')
                        'f' -> out.append('\u000c')
                        'n' -> out.append('\n')
                        'r' -> out.append('\r')
                        't' -> out.append('\t')
                        'u' -> {
                            if (pos + 4 > input.length) throw IllegalArgumentException("Bad unicode escape")
                            out.append(input.substring(pos, pos + 4).toInt(16).toChar())
                            pos += 4
                        }
                        else -> throw IllegalArgumentException("Unknown escape '\\$esc'")
                    }
                }
                else -> out.append(c)
            }
        }
        throw IllegalArgumentException("Unterminated string")
    }

    private fun parseNumber(): Number {
        val start = pos
        while (pos < input.length && input[pos] in "-0123456789.eE+") {
            pos++
        }
        val raw = input.substring(start, pos)
        return raw.toLongOrNull() ?: raw.toDouble()
    }

    private fun expectLiteral(lit: String) {
        if (!input.startsWith(lit, pos)) throw IllegalArgumentException("Expected $lit")
        pos += lit.length
    }

    private fun skipWs() {
        while (pos < input.length && input[pos] in " \t\r\n") {
            pos++
        }
    }
}
