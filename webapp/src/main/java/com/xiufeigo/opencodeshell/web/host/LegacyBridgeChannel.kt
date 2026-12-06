package com.xiufeigo.opencodeshell.web.host

import android.webkit.JavascriptInterface
import org.json.JSONArray
import org.json.JSONObject
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64

/** The Javascript interface is visible to every frame. A per-document token limits who can call it. */
class LegacyBridgeChannel(private val bridge: WebHostBridge) {
    private fun capability() = Base64.getUrlEncoder().withoutPadding().encodeToString(ByteArray(32).also { SecureRandom().nextBytes(it) })
    private val token = capability()
    private val diagnosticToken = capability()
    private val diagnosticMethods = setOf("retry")
    @Volatile private var active = true

    @JavascriptInterface
    fun invoke(capability: String, method: String, arguments: String): String {
        val diagnostic = MessageDigest.isEqual(diagnosticToken.toByteArray(), capability.toByteArray())
        val main = MessageDigest.isEqual(token.toByteArray(), capability.toByteArray())
        check(active && (diagnostic || main)) { "Untrusted native bridge caller" }
        if (diagnostic) {
            require(method in diagnosticMethods) { "Diagnostic pages can only retry startup" }
            bridge.retry()
        } else {
            require(method == "runeDiagnostic") { "Unknown bridge method: $method" }
            RuneDiagnostic.parse(arguments)?.let(bridge::reportRune)
        }
        return JSONObject().put("value", JSONObject.NULL).toString()
    }

    fun runeDocumentStart(bootstrapSource: String, origin: String): String =
        RuneBootstrapScript.documentStart(bootstrapSource, token, origin)

    fun script(origins: Set<String>, diagnostic: Boolean = false): String {
        check(diagnostic) { "The rune document does not receive a host facade" }
        return """
            (() => {
              if (window !== window.top || !${JSONArray(origins.toList())}.includes(location.origin)) return;
              const raw = window.${WebHostBridge.INJECT_NAME};
              const token = ${JSONObject.quote(diagnosticToken)};
              const facade = {};
              for (const method of ${JSONArray(diagnosticMethods.toList())}) {
                facade[method] = (...args) => JSON.parse(raw.invoke(token, method, JSON.stringify(args))).value;
              }
              window.${WebHostBridge.INJECT_NAME} = Object.freeze(facade);
            })();
        """.trimIndent()
    }

    fun close() { active = false }
}
