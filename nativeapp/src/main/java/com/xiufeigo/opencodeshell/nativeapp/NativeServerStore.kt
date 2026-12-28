package com.xiufeigo.opencodeshell.nativeapp

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import java.io.File
import java.io.FileOutputStream
import java.security.KeyStore
import java.util.Arrays
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Pure JVM-testable binary frame and JSON state codec for [NativeServerStore]'s AES-256-GCM vault.
 */
internal object NativeServerVaultCodec {
    const val VERSION: Byte = 0x01
    const val IV_BYTES = 12
    const val TAG_BYTES = 16
    const val TAG_BITS = TAG_BYTES * 8
    val AAD: ByteArray = "oc_native_server_vault_v1".toByteArray(Charsets.UTF_8)

    data class VaultState(
        val profiles: List<NativeServerProfile>,
        val activeUrl: String?,
        val signedOut: Boolean,
    )

    fun packFrame(iv: ByteArray, ciphertextWithTag: ByteArray): ByteArray {
        require(iv.size == IV_BYTES) { "Invalid GCM IV length: ${iv.size}" }
        require(ciphertextWithTag.size >= TAG_BYTES) {
            "Invalid GCM ciphertext length: ${ciphertextWithTag.size}"
        }
        val out = ByteArray(1 + IV_BYTES + ciphertextWithTag.size)
        out[0] = VERSION
        System.arraycopy(iv, 0, out, 1, IV_BYTES)
        System.arraycopy(ciphertextWithTag, 0, out, 1 + IV_BYTES, ciphertextWithTag.size)
        return out
    }

    fun unpackFrame(frame: ByteArray): Pair<ByteArray, ByteArray> {
        require(frame.size >= 1 + IV_BYTES + TAG_BYTES) {
            "Truncated native server vault frame (${frame.size} bytes)"
        }
        require(frame[0] == VERSION) {
            "Unsupported native server vault version: ${frame[0].toInt() and 0xFF}"
        }
        val iv = frame.copyOfRange(1, 1 + IV_BYTES)
        val ciphertextWithTag = frame.copyOfRange(1 + IV_BYTES, frame.size)
        return iv to ciphertextWithTag
    }

    fun encodeState(state: VaultState): ByteArray {
        val active = state.activeUrl
            ?.let { NativeServerProfile.normalizeServerUrl(it) }
            ?.takeIf { url -> state.profiles.any { it.url == url } }
            ?: state.profiles.firstOrNull()?.url
            ?: ""
        val profilesJson = NativeServerProfile.encodeProfilesJson(
            state.profiles,
            active.ifEmpty { null },
            includePasswords = true,
        )
        val json = buildString {
            append("{\"v\":1,\"activeUrl\":")
            append(NativeServerProfile.quoteJsonString(active))
            append(",\"signedOut\":")
            append(state.signedOut)
            append(",\"profiles\":")
            append(profilesJson)
            append('}')
        }
        return json.toByteArray(Charsets.UTF_8)
    }

    fun decodeState(plaintext: ByteArray): VaultState {
        val raw = String(plaintext, Charsets.UTF_8)
        val obj = JsonReader(raw).parseValue() as? Map<*, *>
            ?: throw IllegalArgumentException("Invalid native server vault JSON root")
        val version = (obj["v"] as? Number)?.toInt()
        require(version == 1) { "Unsupported native server vault payload version: $version" }
        val signedOut = obj["signedOut"] as? Boolean ?: false
        val rawProfiles = obj["profiles"] as? List<*>
            ?: throw IllegalArgumentException("Missing native server vault profiles array")
        val list = ArrayList<NativeServerProfile>(rawProfiles.size)
        for (item in rawProfiles) {
            val map = item as? Map<*, *> ?: continue
            val url = NativeServerProfile.normalizeServerUrl(map["url"] as? String) ?: continue
            val username = (map["username"] as? String)?.trim()
                ?.ifEmpty { NativeServerProfile.DEFAULT_USERNAME }
                ?: NativeServerProfile.DEFAULT_USERNAME
            val password = (map["password"] as? String)?.trim().orEmpty()
            val displayName = ((map["displayName"] as? String) ?: (map["name"] as? String))?.trim().orEmpty()
            val rawHeaders = (map["headers"] as? List<*>)?.mapNotNull { h ->
                val hm = h as? Map<*, *> ?: return@mapNotNull null
                val n = hm["name"] as? String ?: return@mapNotNull null
                val v = hm["value"] as? String ?: ""
                HeaderEntry(n, v)
            }.orEmpty()
            list.removeAll { it.url == url }
            list.add(
                NativeServerProfile(
                    url = url,
                    username = username,
                    password = password,
                    displayName = displayName,
                    headers = NativeServerProfile.sanitizeHeaders(rawHeaders),
                ),
            )
        }
        val active = NativeServerProfile.normalizeServerUrl(obj["activeUrl"] as? String)
            ?.takeIf { url -> list.any { it.url == url } }
            ?: list.firstOrNull()?.url
        return VaultState(profiles = list, activeUrl = active, signedOut = signedOut)
    }

    fun applySaveOrReplace(
        state: VaultState,
        profile: NativeServerProfile,
        originalUrl: String? = null,
        keepExistingPasswordIfBlank: Boolean = false,
        setActive: Boolean = true,
    ): VaultState {
        val cleanUrl = NativeServerProfile.normalizeServerUrl(profile.url)
            ?: throw IllegalArgumentException("Invalid server URL")
        val oldUrl = originalUrl?.trim()?.takeIf { it.isNotEmpty() }
            ?.let { NativeServerProfile.normalizeServerUrl(it) }
        val existing = oldUrl?.let { o -> state.profiles.firstOrNull { it.url == o } }
            ?: state.profiles.firstOrNull { it.url == cleanUrl }
        val incomingPassword = profile.password.trim()
        val finalPassword = if (incomingPassword.isEmpty() && keepExistingPasswordIfBlank && existing != null) {
            existing.password
        } else {
            incomingPassword
        }
        val clean = profile.copy(
            url = cleanUrl,
            username = profile.username.trim().ifEmpty { NativeServerProfile.DEFAULT_USERNAME },
            password = finalPassword,
            displayName = profile.displayName.trim(),
            headers = NativeServerProfile.sanitizeHeaders(profile.headers),
        )
        val updated = if (oldUrl != null) {
            val idx = state.profiles.indexOfFirst { it.url == oldUrl }
            if (idx >= 0) {
                val out = ArrayList<NativeServerProfile>(state.profiles.size)
                for (i in state.profiles.indices) {
                    val item = state.profiles[i]
                    when {
                        i == idx -> out.add(clean)
                        item.url == cleanUrl -> Unit
                        else -> out.add(item)
                    }
                }
                out
            } else {
                state.profiles.filterNot { it.url == cleanUrl } + clean
            }
        } else {
            state.profiles.filterNot { it.url == cleanUrl } + clean
        }
        val nextActive = when {
            setActive -> cleanUrl
            oldUrl != null && state.activeUrl == oldUrl -> cleanUrl
            else -> state.activeUrl?.takeIf { u -> updated.any { it.url == u } } ?: cleanUrl
        }
        val nextSignedOut = if (setActive) false else state.signedOut && updated.isNotEmpty()
        return VaultState(profiles = updated, activeUrl = nextActive, signedOut = nextSignedOut)
    }
}

/**
 * Encrypted multi-server persistence for saved remote OpenCode profiles (URL, Basic Auth username,
 * password, display name, custom headers, and active URL).
 *
 * Uses a direct `AndroidKeyStore` AES-256-GCM binary vault (`oc_native_server_vault.bin`) in
 * `noBackupFilesDir` to avoid Tink `EncryptedSharedPreferences` cold-start overhead. Legacy
 * `oc_native_server_secrets` XML files are migrated transparently once and cleared.
 * Keystore failures fail explicitly; plaintext is never written to disk.
 *
 * A separate plain preference file ([HINT_FILE]) caches only non-secret booleans so launcher
 * cold starts can skip Keystore IPC when unpaired and otherwise load secrets off the UI thread.
 */
object NativeServerStore {
    private const val VAULT_FILE = "oc_native_server_vault.bin"
    private const val VAULT_TMP_FILE = "oc_native_server_vault.bin.tmp"
    private const val KEY_ALIAS = "oc_native_server_vault_v1"
    private const val ANDROID_KEYSTORE = "AndroidKeyStore"
    private const val TRANSFORMATION = "AES/GCM/NoPadding"

    private const val LEGACY_FILE = "oc_native_server_secrets"
    private const val HINT_FILE = "oc_native_launch_hint.bin"
    private const val HINT_TMP_FILE = "oc_native_launch_hint.bin.tmp"
    private const val HINT_BYTE_READY: Byte = 0x01
    private const val HINT_BYTE_NEEDS_PAIRING: Byte = 0x02

    // Legacy EncryptedSharedPreferences keys (one-time migration only)
    private const val KEY_PROFILES_JSON = "server_profiles_json"
    private const val KEY_ACTIVE_URL = "active_server_url"
    private const val KEY_SIGNED_OUT = "server_signed_out"
    private const val LEGACY_KEY_URL = "server_url"
    private const val LEGACY_KEY_USERNAME = "server_username"
    private const val LEGACY_KEY_PASSWORD = "server_password"
    private const val LEGACY_KEY_NAME = "server_name"
    private const val LEGACY_KEY_HEADERS = "server_headers_json"

    enum class AutoConnectHint {
        LIKELY_READY,
        NEEDS_PAIRING,
        UNKNOWN,
    }

    data class LaunchBundle(
        val active: NativeServerProfile,
        val encodedServersJson: String,
    )

    private class CachedVault(
        val lastModified: Long,
        val length: Long,
        val state: NativeServerVaultCodec.VaultState,
    )

    @Volatile
    private var cachedVault: CachedVault? = null

    /** Drops the cached vault snapshot so cross-process edits are re-read from disk. */
    fun invalidateCache() {
        synchronized(this) {
            cachedVault = null
        }
    }

    /** Fast non-Keystore check of whether the launcher should try auto-connecting. */
    fun peekAutoConnectHint(context: Context): AutoConnectHint {
        val hint = File(context.applicationContext.noBackupFilesDir, HINT_FILE)
        if (!hint.exists() || hint.length() != 1L) {
            return AutoConnectHint.UNKNOWN
        }
        return runCatching {
            when (hint.readBytes().firstOrNull()) {
                HINT_BYTE_READY -> AutoConnectHint.LIKELY_READY
                HINT_BYTE_NEEDS_PAIRING -> AutoConnectHint.NEEDS_PAIRING
                else -> AutoConnectHint.UNKNOWN
            }
        }.getOrDefault(AutoConnectHint.UNKNOWN)
    }

    private fun writeHint(context: Context, hasProfile: Boolean, signedOut: Boolean) {
        val dir = context.applicationContext.noBackupFilesDir
        if (!dir.exists() && !dir.mkdirs()) return
        val target = File(dir, HINT_FILE)
        val tmp = File(dir, HINT_TMP_FILE)
        val byte = if (hasProfile && !signedOut) HINT_BYTE_READY else HINT_BYTE_NEEDS_PAIRING
        runCatching {
            FileOutputStream(tmp).use { fos ->
                fos.write(byteArrayOf(byte))
                fos.fd.sync()
            }
            if (!tmp.renameTo(target)) {
                FileOutputStream(target).use { fos ->
                    fos.write(byteArrayOf(byte))
                    fos.fd.sync()
                }
                tmp.delete()
            }
        }
    }

    private fun vaultFile(context: Context): File =
        File(context.applicationContext.noBackupFilesDir, VAULT_FILE)

    private fun legacyPrefsXmlFile(context: Context): File =
        File(context.applicationContext.applicationInfo.dataDir, "shared_prefs/$LEGACY_FILE.xml")

    private fun getOrCreateSecretKey(): SecretKey {
        val ks = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        val existing = ks.getKey(KEY_ALIAS, null)
        if (existing is SecretKey) return existing
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        val spec = KeyGenParameterSpec.Builder(
            KEY_ALIAS,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .setRandomizedEncryptionRequired(true)
            .build()
        generator.init(spec)
        return generator.generateKey()
    }

    private fun writeVaultLocked(context: Context, state: NativeServerVaultCodec.VaultState) {
        val appCtx = context.applicationContext
        val plaintext = NativeServerVaultCodec.encodeState(state)
        var iv: ByteArray? = null
        var ciphertext: ByteArray? = null
        var frame: ByteArray? = null
        try {
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.ENCRYPT_MODE, getOrCreateSecretKey())
            iv = cipher.iv
            check(iv != null && iv.size == NativeServerVaultCodec.IV_BYTES) {
                "Android Keystore returned invalid GCM IV"
            }
            cipher.updateAAD(NativeServerVaultCodec.AAD)
            ciphertext = cipher.doFinal(plaintext)
            frame = NativeServerVaultCodec.packFrame(iv, ciphertext)

            val target = vaultFile(appCtx)
            val parent = target.parentFile ?: appCtx.noBackupFilesDir
            if (!parent.exists() && !parent.mkdirs()) {
                error("Cannot create native server vault directory")
            }
            val tmp = File(parent, VAULT_TMP_FILE)
            FileOutputStream(tmp).use { fos ->
                fos.write(frame)
                fos.fd.sync()
            }
            if (!tmp.renameTo(target)) {
                FileOutputStream(target).use { fos ->
                    fos.write(frame)
                    fos.fd.sync()
                }
                tmp.delete()
            }
            cachedVault = CachedVault(target.lastModified(), target.length(), state)
        } finally {
            Arrays.fill(plaintext, 0.toByte())
            iv?.let { Arrays.fill(it, 0.toByte()) }
            ciphertext?.let { Arrays.fill(it, 0.toByte()) }
            frame?.let { Arrays.fill(it, 0.toByte()) }
        }
        writeHint(appCtx, hasProfile = state.profiles.isNotEmpty(), signedOut = state.signedOut)
    }

    private fun readVaultLocked(context: Context): NativeServerVaultCodec.VaultState {
        val appCtx = context.applicationContext
        val file = vaultFile(appCtx)
        if (file.exists()) {
            val mtime = file.lastModified()
            val len = file.length()
            val hit = cachedVault
            if (hit != null && hit.lastModified == mtime && hit.length == len) {
                return hit.state
            }
            val frame = file.readBytes()
            val (iv, ciphertext) = NativeServerVaultCodec.unpackFrame(frame)
            var plaintext: ByteArray? = null
            return try {
                val cipher = Cipher.getInstance(TRANSFORMATION)
                val key = getOrCreateSecretKey()
                cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(NativeServerVaultCodec.TAG_BITS, iv))
                cipher.updateAAD(NativeServerVaultCodec.AAD)
                plaintext = cipher.doFinal(ciphertext)
                val state = NativeServerVaultCodec.decodeState(plaintext)
                cachedVault = CachedVault(mtime, len, state)
                state
            } finally {
                Arrays.fill(frame, 0.toByte())
                Arrays.fill(iv, 0.toByte())
                Arrays.fill(ciphertext, 0.toByte())
                plaintext?.let { Arrays.fill(it, 0.toByte()) }
            }
        }

        if (legacyPrefsXmlFile(appCtx).exists()) {
            val migrated = migrateFromLegacyEncryptedPrefs(appCtx)
            if (migrated != null) {
                return migrated
            }
        }

        val empty = NativeServerVaultCodec.VaultState(
            profiles = emptyList(),
            activeUrl = null,
            signedOut = false,
        )
        cachedVault = CachedVault(0L, 0L, empty)
        return empty
    }

    /**
     * One-time migration isolated in a dedicated method so Tink / `EncryptedSharedPreferences`
     * classes are never loaded on normal cold starts once the direct Keystore vault exists.
     */
    private fun migrateFromLegacyEncryptedPrefs(appCtx: Context): NativeServerVaultCodec.VaultState? {
        val masterKey = MasterKey.Builder(appCtx)
            .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
            .build()
        val p = EncryptedSharedPreferences.create(
            appCtx,
            LEGACY_FILE,
            masterKey,
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM,
        )
        val signedOut = p.getBoolean(KEY_SIGNED_OUT, false)
        val rawProfiles = p.getString(KEY_PROFILES_JSON, null)
        val state = if (rawProfiles != null) {
            val list = NativeServerProfile.parseProfilesJson(rawProfiles)
            val active = NativeServerProfile.normalizeServerUrl(p.getString(KEY_ACTIVE_URL, null))
                ?.takeIf { url -> list.any { it.url == url } }
                ?: list.firstOrNull()?.url
            NativeServerVaultCodec.VaultState(list, active, signedOut)
        } else {
            val legacyUrl = NativeServerProfile.normalizeServerUrl(p.getString(LEGACY_KEY_URL, null))
            if (legacyUrl == null) {
                p.edit().clear().commit()
                return null
            }
            val legacyProfile = NativeServerProfile(
                url = legacyUrl,
                username = p.getString(LEGACY_KEY_USERNAME, null)?.trim()
                    ?.ifEmpty { NativeServerProfile.DEFAULT_USERNAME }
                    ?: NativeServerProfile.DEFAULT_USERNAME,
                password = p.getString(LEGACY_KEY_PASSWORD, null)?.trim().orEmpty(),
                displayName = p.getString(LEGACY_KEY_NAME, null)?.trim().orEmpty(),
                headers = NativeServerProfile.parseHeadersJson(p.getString(LEGACY_KEY_HEADERS, null)),
            )
            NativeServerVaultCodec.VaultState(listOf(legacyProfile), legacyUrl, signedOut)
        }
        writeVaultLocked(appCtx, state)
        p.edit().clear().commit()
        legacyPrefsXmlFile(appCtx).delete()
        return state
    }

    /** Returns all saved profiles ordered with most recently saved/active preserved. */
    fun loadAll(context: Context): List<NativeServerProfile> = synchronized(this) {
        readVaultLocked(context).profiles
    }

    /** Returns the active server profile (if any), ignoring signed-out state. */
    fun loadActive(context: Context): NativeServerProfile? = synchronized(this) {
        val state = readVaultLocked(context)
        state.profiles.firstOrNull { it.url == state.activeUrl } ?: state.profiles.firstOrNull()
    }

    /**
     * Reads the vault once, refreshes the non-secret launch hint, and returns both the
     * active profile and encoded server list JSON for Rust (or `null` when unpaired/signed out).
     */
    fun loadAutoConnectBundle(context: Context): LaunchBundle? = synchronized(this) {
        val state = readVaultLocked(context)
        writeHint(context, hasProfile = state.profiles.isNotEmpty(), signedOut = state.signedOut)
        if (state.signedOut) {
            return null
        }
        val activeProfile = state.profiles.firstOrNull { it.url == state.activeUrl }
            ?: state.profiles.firstOrNull()
            ?: return null
        val encoded = NativeServerProfile.encodeProfilesJson(
            state.profiles,
            activeProfile.url,
            includePasswords = true,
        )
        LaunchBundle(activeProfile, encoded)
    }

    /** Returns the active stored profile for auto-launch, or `null` when unpaired or explicitly signed out. */
    fun loadAutoConnect(context: Context): NativeServerProfile? = synchronized(this) {
        val state = readVaultLocked(context)
        if (state.signedOut) {
            return null
        }
        state.profiles.firstOrNull { it.url == state.activeUrl } ?: state.profiles.firstOrNull()
    }

    /** Returns the active profile for UI prefill. */
    fun loadPrefill(context: Context): NativeServerProfile? = loadActive(context)

    /** Returns the saved profile matching [url], or `null` if not found. */
    fun findByUrl(context: Context, url: String): NativeServerProfile? = synchronized(this) {
        val norm = NativeServerProfile.normalizeServerUrl(url) ?: return null
        readVaultLocked(context).profiles.firstOrNull { it.url == norm }
    }

    /** Upserts or replaces [profile] in place (when [originalUrl] is provided) and returns the saved profile. */
    fun saveOrReplace(
        context: Context,
        profile: NativeServerProfile,
        originalUrl: String? = null,
        keepExistingPasswordIfBlank: Boolean = false,
        setActive: Boolean = true,
    ): NativeServerProfile = synchronized(this) {
        val state = readVaultLocked(context)
        val next = NativeServerVaultCodec.applySaveOrReplace(
            state = state,
            profile = profile,
            originalUrl = originalUrl,
            keepExistingPasswordIfBlank = keepExistingPasswordIfBlank,
            setActive = setActive,
        )
        writeVaultLocked(context, next)
        val cleanUrl = NativeServerProfile.normalizeServerUrl(profile.url)!!
        next.profiles.first { it.url == cleanUrl }
    }

    /** Upserts [profile], sets it active, and clears the signed-out flag. */
    fun save(context: Context, profile: NativeServerProfile) {
        saveOrReplace(
            context = context,
            profile = profile,
            originalUrl = null,
            keepExistingPasswordIfBlank = false,
            setActive = true,
        )
    }

    /** Removes the profile matching [url]; picks the next remaining profile as active if deleted. */
    fun delete(context: Context, url: String): Boolean = synchronized(this) {
        val norm = NativeServerProfile.normalizeServerUrl(url) ?: return false
        val state = readVaultLocked(context)
        val next = state.profiles.filterNot { it.url == norm }
        if (next.size == state.profiles.size) return false
        val nextActive = if (state.activeUrl == norm) next.firstOrNull()?.url else state.activeUrl
        writeVaultLocked(
            context,
            NativeServerVaultCodec.VaultState(next, nextActive, signedOut = next.isEmpty()),
        )
        true
    }

    /** Marks [url] as the active profile if present and clears signed-out state. */
    fun setActive(context: Context, url: String): NativeServerProfile? = synchronized(this) {
        val norm = NativeServerProfile.normalizeServerUrl(url) ?: return null
        val state = readVaultLocked(context)
        val hit = state.profiles.firstOrNull { it.url == norm } ?: return null
        writeVaultLocked(
            context,
            NativeServerVaultCodec.VaultState(state.profiles, norm, signedOut = false),
        )
        hit
    }

    /** Clears the saved password for the active (or specified) server and marks signed-out while keeping URL/headers. */
    fun clearPassword(context: Context, url: String? = null) = synchronized(this) {
        val state = readVaultLocked(context)
        val target = NativeServerProfile.normalizeServerUrl(url) ?: state.activeUrl
        val updated = state.profiles.map { item ->
            if (item.url == target) item.copy(password = "") else item
        }
        writeVaultLocked(
            context,
            NativeServerVaultCodec.VaultState(updated, state.activeUrl, signedOut = true),
        )
    }

    /** Encodes all profiles for the Rust launch configuration and live server changes. */
    fun encodeAllForRust(context: Context, selectUrl: String? = null): String = synchronized(this) {
        val state = readVaultLocked(context)
        NativeServerProfile.encodeProfilesJson(
            state.profiles,
            selectUrl ?: state.activeUrl,
            includePasswords = true,
        )
    }

    /** Removes all stored server configuration from this device. */
    fun clearAll(context: Context) = synchronized(this) {
        val appCtx = context.applicationContext
        val file = vaultFile(appCtx)
        if (file.exists() && !file.delete()) {
            error("Cannot delete native server vault")
        }
        File(appCtx.noBackupFilesDir, VAULT_TMP_FILE).delete()
        legacyPrefsXmlFile(appCtx).delete()
        cachedVault = CachedVault(
            0L,
            0L,
            NativeServerVaultCodec.VaultState(emptyList(), null, signedOut = false),
        )
        writeHint(appCtx, hasProfile = false, signedOut = false)
    }
}
