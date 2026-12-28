package com.xiufeigo.opencodeshell.nativeapp

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class NativeServerVaultCodecTest {

    @Test
    fun framePackAndUnpackRoundTrip() {
        val iv = ByteArray(NativeServerVaultCodec.IV_BYTES) { (it + 1).toByte() }
        val ciphertext = ByteArray(NativeServerVaultCodec.TAG_BYTES + 12) { (it + 40).toByte() }
        val frame = NativeServerVaultCodec.packFrame(iv, ciphertext)
        assertEquals(NativeServerVaultCodec.VERSION, frame[0])
        val (unpackedIv, unpackedCipher) = NativeServerVaultCodec.unpackFrame(frame)
        assertArrayEquals(iv, unpackedIv)
        assertArrayEquals(ciphertext, unpackedCipher)
    }

    @Test(expected = IllegalArgumentException::class)
    fun unpackRejectsTruncatedFrame() {
        NativeServerVaultCodec.unpackFrame(byteArrayOf(0x01, 0x02, 0x03))
    }

    @Test(expected = IllegalArgumentException::class)
    fun unpackRejectsUnsupportedVersion() {
        val frame = ByteArray(1 + NativeServerVaultCodec.IV_BYTES + NativeServerVaultCodec.TAG_BYTES)
        frame[0] = 0x02
        NativeServerVaultCodec.unpackFrame(frame)
    }

    @Test
    fun stateEncodeAndDecodePreservesProfilesHeadersAndFlags() {
        val original = NativeServerVaultCodec.VaultState(
            profiles = listOf(
                NativeServerProfile(
                    url = "https://one.example.com:8443/oc",
                    username = "alice",
                    password = "p\"a\\ss]1",
                    displayName = "Primary \"Box\"",
                    headers = listOf(HeaderEntry("X-Custom", "val-with-bracket]")),
                ),
                NativeServerProfile(
                    url = "http://192.168.1.10:4096",
                    username = "opencode",
                    password = "",
                    displayName = "LAN",
                    headers = emptyList(),
                ),
            ),
            activeUrl = "http://192.168.1.10:4096",
            signedOut = true,
        )
        val encoded = NativeServerVaultCodec.encodeState(original)
        val decoded = NativeServerVaultCodec.decodeState(encoded)
        assertEquals(original.activeUrl, decoded.activeUrl)
        assertEquals(original.signedOut, decoded.signedOut)
        assertEquals(original.profiles, decoded.profiles)
    }

    @Test
    fun emptyStateRoundTrips() {
        val empty = NativeServerVaultCodec.VaultState(emptyList(), null, signedOut = false)
        val decoded = NativeServerVaultCodec.decodeState(NativeServerVaultCodec.encodeState(empty))
        assertTrue(decoded.profiles.isEmpty())
        assertEquals(null, decoded.activeUrl)
        assertEquals(false, decoded.signedOut)
    }

    @Test
    fun applySaveOrReplaceKeepsPasswordAndPositionWhenEditingInPlace() {
        val first = NativeServerProfile(
            url = "https://one.example.com",
            username = "alice",
            password = "secret-one",
            displayName = "One",
            headers = listOf(HeaderEntry("X-A", "1")),
        )
        val second = NativeServerProfile(
            url = "https://two.example.com",
            username = "bob",
            password = "secret-two",
            displayName = "Two",
            headers = emptyList(),
        )
        val state = NativeServerVaultCodec.VaultState(listOf(first, second), first.url, signedOut = false)
        val updated = NativeServerVaultCodec.applySaveOrReplace(
            state = state,
            profile = first.copy(
                password = "",
                displayName = "One Renamed",
                headers = listOf(HeaderEntry("X-B", "2")),
            ),
            originalUrl = first.url,
            keepExistingPasswordIfBlank = true,
            setActive = false,
        )
        assertEquals(2, updated.profiles.size)
        assertEquals("https://one.example.com", updated.profiles[0].url)
        assertEquals("https://two.example.com", updated.profiles[1].url)
        assertEquals("secret-one", updated.profiles[0].password)
        assertEquals("One Renamed", updated.profiles[0].displayName)
        assertEquals(listOf(HeaderEntry("X-B", "2")), updated.profiles[0].headers)
        assertEquals("https://one.example.com", updated.activeUrl)
    }

    @Test
    fun applySaveOrReplaceUpdatesUrlAndActiveUrlInPlace() {
        val first = NativeServerProfile(
            url = "https://old.example.com",
            username = "opencode",
            password = "pw1",
            displayName = "Old",
            headers = emptyList(),
        )
        val second = NativeServerProfile(
            url = "https://two.example.com",
            username = "opencode",
            password = "pw2",
            displayName = "Two",
            headers = emptyList(),
        )
        val state = NativeServerVaultCodec.VaultState(listOf(first, second), first.url, signedOut = false)
        val updated = NativeServerVaultCodec.applySaveOrReplace(
            state = state,
            profile = first.copy(url = "https://new.example.com/", password = "pw-new", displayName = "New"),
            originalUrl = first.url,
            keepExistingPasswordIfBlank = false,
            setActive = false,
        )
        assertEquals(2, updated.profiles.size)
        assertEquals("https://new.example.com", updated.profiles[0].url)
        assertEquals("pw-new", updated.profiles[0].password)
        assertEquals("New", updated.profiles[0].displayName)
        assertEquals("https://new.example.com", updated.activeUrl)
    }

    @Test
    fun applySaveOrReplaceDeduplicatesWhenEditedUrlMatchesAnotherEntry() {
        val first = NativeServerProfile(
            url = "https://one.example.com",
            username = "opencode",
            password = "pw1",
            displayName = "One",
            headers = emptyList(),
        )
        val second = NativeServerProfile(
            url = "https://two.example.com",
            username = "opencode",
            password = "pw2",
            displayName = "Two",
            headers = emptyList(),
        )
        val state = NativeServerVaultCodec.VaultState(listOf(first, second), second.url, signedOut = false)
        val updated = NativeServerVaultCodec.applySaveOrReplace(
            state = state,
            profile = first.copy(url = "https://two.example.com", password = "", displayName = "Merged"),
            originalUrl = first.url,
            keepExistingPasswordIfBlank = true,
            setActive = false,
        )
        assertEquals(1, updated.profiles.size)
        assertEquals("https://two.example.com", updated.profiles[0].url)
        assertEquals("pw1", updated.profiles[0].password)
        assertEquals("Merged", updated.profiles[0].displayName)
        assertEquals("https://two.example.com", updated.activeUrl)
    }

    @Test
    fun encodeProfilesJsonSkipsInvalidFirstProfileWithoutLeadingComma() {
        val invalid = NativeServerProfile(url = "ftp://invalid.example.com", displayName = "Bad")
        val valid = NativeServerProfile(url = "https://ok.example.com", displayName = "Good")
        val json = NativeServerProfile.encodeProfilesJson(listOf(invalid, valid))
        assertTrue("Expected no leading comma: $json", json.startsWith("[{\"url\":"))
        val decoded = NativeServerProfile.parseProfilesJson(json)
        assertEquals(1, decoded.size)
        assertEquals("https://ok.example.com", decoded[0].url)
    }
}
