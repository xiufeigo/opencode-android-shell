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
}
