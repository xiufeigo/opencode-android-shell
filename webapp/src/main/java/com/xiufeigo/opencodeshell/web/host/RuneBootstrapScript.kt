package com.xiufeigo.opencodeshell.web.host

object RuneBootstrapScript {
    fun documentStart(source: String, token: String, origin: String): String = buildString {
        append("(() => {\n")
        append("  if (window !== window.top) return;\n")
        append("  if (location.origin !== ${jsString(origin)}) return;\n")
        append("  const raw = window.${WebHostBridge.INJECT_NAME};\n")
        append("  const token = ${jsString(token)};\n")
        append("  const send = (payload) => {\n")
        append("    try {\n")
        append("      if (!raw || typeof raw.invoke !== \"function\" || !payload || typeof payload !== \"object\") return;\n")
        append("      raw.invoke(token, \"runeDiagnostic\", JSON.stringify([payload]));\n")
        append("    } catch (ignored) {}\n")
        append("  };\n")
        append(source.trim())
        append("\n})();\n")
    }

    private fun jsString(value: String): String = buildString {
        append('"')
        for (ch in value) {
            when (ch) {
                '\\' -> append("\\\\")
                '"' -> append("\\\"")
                '\n' -> append("\\n")
                '\r' -> append("\\r")
                else -> {
                    if (ch.code < 0x20) throw IllegalArgumentException("bootstrap literal")
                    append(ch)
                }
            }
        }
        append('"')
    }
}
