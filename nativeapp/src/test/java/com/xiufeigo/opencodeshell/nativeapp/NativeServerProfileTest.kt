package com.xiufeigo.opencodeshell.nativeapp

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class NativeServerProfileTest {

    @Test
    fun normalizeServerUrlHandlesSchemeTrailingSlashesAndRejectsInvalid() {
        assertEquals("http://192.168.1.20:4096", NativeServerProfile.normalizeServerUrl("192.168.1.20:4096/"))
        assertEquals("http://localhost:4096", NativeServerProfile.normalizeServerUrl("localhost:4096"))
        assertEquals("https://opencode.example.com/sub", NativeServerProfile.normalizeServerUrl("https://opencode.example.com/sub///"))
        assertNull(NativeServerProfile.normalizeServerUrl("https://user:pw@example.com"))
        assertNull(NativeServerProfile.normalizeServerUrl("http://example.com?a=1"))
        assertNull(NativeServerProfile.normalizeServerUrl("ftp://example.com"))
        assertNull(NativeServerProfile.normalizeServerUrl("javascript:alert(1)"))
        assertNull(NativeServerProfile.normalizeServerUrl("   "))
    }

    @Test
    fun sanitizeHeadersRejectsProtectedAndNewlinesAndDeduplicates() {
        val cleaned = NativeServerProfile.sanitizeHeaders(
            listOf(
                HeaderEntry(" CF-Access-Client-Id ", " id-1 "),
                HeaderEntry("Authorization", "Basic evil"),
                HeaderEntry("Cookie", "sid=1"),
                HeaderEntry("X-OpenCode-Ticket", "1"),
                HeaderEntry("Host", "evil.example"),
                HeaderEntry("X-Custom", "bad\r\nvalue"),
                HeaderEntry("X-Custom", "first"),
                HeaderEntry("x-custom", "second"),
            ),
        )
        assertEquals(
            listOf(
                HeaderEntry("CF-Access-Client-Id", "id-1"),
                HeaderEntry("x-custom", "second"),
            ),
            cleaned,
        )
    }

    @Test
    fun parseProfileJsonRoundTripsCredentialsAndHeaders() {
        val raw = """
            {
              "url": "https://box.tail.ts.net/",
              "username": "alice",
              "password": "pw \"quoted\"\n",
              "name": "Home Studio",
              "headers": [
                {"name": "X-Proxy-Token", "value": "cf-access-ok"},
                {"name": "Cookie", "value": "ignored"}
              ]
            }
        """.trimIndent()
        val parsed = NativeServerProfile.parseProfileJson(raw)
        assertNotNull(parsed)
        parsed!!
        assertEquals("https://box.tail.ts.net", parsed.url)
        assertEquals("alice", parsed.username)
        assertEquals("pw \"quoted\"", parsed.password)
        assertEquals("Home Studio", parsed.displayName)
        assertEquals(listOf(HeaderEntry("X-Proxy-Token", "cf-access-ok")), parsed.headers)

        val encodedHeaders = NativeServerProfile.encodeHeadersJson(parsed.headers)
        assertEquals(parsed.headers, NativeServerProfile.parseHeadersJson(encodedHeaders))
    }

    @Test
    fun encodeAndParseProfilesListRoundTrips() {
        val list = listOf(
            NativeServerProfile(
                url = "https://one.example.com",
                username = "alice",
                password = "p1",
                displayName = "Primary",
                headers = listOf(HeaderEntry("X-Token", "abc")),
            ),
            NativeServerProfile(
                url = "http://192.168.1.5:4096",
                username = "opencode",
                password = "p2",
                displayName = "LAN",
                headers = emptyList(),
            ),
        )
        val encoded = NativeServerProfile.encodeProfilesJson(list, selectUrl = "192.168.1.5:4096/")
        val decoded = NativeServerProfile.parseProfilesJson(encoded)
        assertEquals(list, decoded)
    }
}
