package com.xiufeigo.opencodeshell.nativeapp

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey

/**
 * Encrypted multi-server persistence for saved remote OpenCode profiles (URL, Basic Auth username,
 * password, display name, custom headers, and active URL). Keystore failures fail explicitly.
 */
object NativeServerStore {
    private const val FILE = "oc_native_server_secrets"

    // Current multi-profile keys
    private const val KEY_PROFILES_JSON = "server_profiles_json"
    private const val KEY_ACTIVE_URL = "active_server_url"
    private const val KEY_SIGNED_OUT = "server_signed_out"

    // Legacy single-profile keys (migrated transparently on first access)
    private const val LEGACY_KEY_URL = "server_url"
    private const val LEGACY_KEY_USERNAME = "server_username"
    private const val LEGACY_KEY_PASSWORD = "server_password"
    private const val LEGACY_KEY_NAME = "server_name"
    private const val LEGACY_KEY_HEADERS = "server_headers_json"

    @Volatile
    private var prefs: SharedPreferences? = null

    private fun get(context: Context): SharedPreferences {
        prefs?.let { return it }
        return synchronized(this) {
            prefs ?: create(context.applicationContext).also { prefs = it }
        }
    }

    private fun create(context: Context): SharedPreferences {
        val masterKey = MasterKey.Builder(context)
            .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
            .build()
        return EncryptedSharedPreferences.create(
            context,
            FILE,
            masterKey,
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM,
        )
    }

    private fun loadStateLocked(p: SharedPreferences): Pair<List<NativeServerProfile>, String?> {
        val rawProfiles = p.getString(KEY_PROFILES_JSON, null)
        if (rawProfiles != null) {
            val list = NativeServerProfile.parseProfilesJson(rawProfiles)
            val active = NativeServerProfile.normalizeServerUrl(p.getString(KEY_ACTIVE_URL, null))
                ?.takeIf { url -> list.any { it.url == url } }
                ?: list.firstOrNull()?.url
            return list to active
        }
        val legacyUrl = NativeServerProfile.normalizeServerUrl(p.getString(LEGACY_KEY_URL, null))
            ?: return emptyList<NativeServerProfile>() to null
        val legacyProfile = NativeServerProfile(
            url = legacyUrl,
            username = p.getString(LEGACY_KEY_USERNAME, null)?.trim()
                ?.ifEmpty { NativeServerProfile.DEFAULT_USERNAME }
                ?: NativeServerProfile.DEFAULT_USERNAME,
            password = p.getString(LEGACY_KEY_PASSWORD, null)?.trim().orEmpty(),
            displayName = p.getString(LEGACY_KEY_NAME, null)?.trim().orEmpty(),
            headers = NativeServerProfile.parseHeadersJson(p.getString(LEGACY_KEY_HEADERS, null)),
        )
        return listOf(legacyProfile) to legacyUrl
    }

    private fun writeStateLocked(
        p: SharedPreferences,
        profiles: List<NativeServerProfile>,
        activeUrl: String?,
        signedOut: Boolean,
    ) {
        val active = activeUrl?.takeIf { url -> profiles.any { it.url == url } } ?: profiles.firstOrNull()?.url
        val ok = p.edit()
            .putString(KEY_PROFILES_JSON, NativeServerProfile.encodeProfilesJson(profiles))
            .putString(KEY_ACTIVE_URL, active.orEmpty())
            .putBoolean(KEY_SIGNED_OUT, signedOut)
            .commit()
        check(ok) { "Cannot persist native server profiles" }
    }

    /** Returns all saved profiles ordered with most recently saved/active preserved. */
    fun loadAll(context: Context): List<NativeServerProfile> = synchronized(this) {
        loadStateLocked(get(context)).first
    }

    /** Returns the active server profile (if any), ignoring signed-out state. */
    fun loadActive(context: Context): NativeServerProfile? = synchronized(this) {
        val (list, active) = loadStateLocked(get(context))
        list.firstOrNull { it.url == active } ?: list.firstOrNull()
    }

    /** Returns the active stored profile for auto-launch, or `null` when unpaired or explicitly signed out. */
    fun loadAutoConnect(context: Context): NativeServerProfile? = synchronized(this) {
        val p = get(context)
        if (p.getBoolean(KEY_SIGNED_OUT, false)) {
            return null
        }
        val (list, active) = loadStateLocked(p)
        list.firstOrNull { it.url == active } ?: list.firstOrNull()
    }

    /** Returns the active profile for UI prefill. */
    fun loadPrefill(context: Context): NativeServerProfile? = loadActive(context)

    /** Upserts [profile], sets it active, and clears the signed-out flag. */
    fun save(context: Context, profile: NativeServerProfile) = synchronized(this) {
        val cleanUrl = NativeServerProfile.normalizeServerUrl(profile.url)
            ?: throw IllegalArgumentException("Invalid server URL")
        val clean = profile.copy(
            url = cleanUrl,
            username = profile.username.trim().ifEmpty { NativeServerProfile.DEFAULT_USERNAME },
            password = profile.password.trim(),
            displayName = profile.displayName.trim(),
            headers = NativeServerProfile.sanitizeHeaders(profile.headers),
        )
        val p = get(context)
        val (existing, _) = loadStateLocked(p)
        val updated = existing.filterNot { it.url == cleanUrl } + clean
        writeStateLocked(p, updated, cleanUrl, signedOut = false)
    }

    /** Removes the profile matching [url]; picks the next remaining profile as active if deleted. */
    fun delete(context: Context, url: String): Boolean = synchronized(this) {
        val norm = NativeServerProfile.normalizeServerUrl(url) ?: return false
        val p = get(context)
        val (existing, active) = loadStateLocked(p)
        val next = existing.filterNot { it.url == norm }
        if (next.size == existing.size) return false
        val nextActive = if (active == norm) next.firstOrNull()?.url else active
        writeStateLocked(p, next, nextActive, signedOut = next.isEmpty())
        true
    }

    /** Marks [url] as the active profile if present and clears signed-out state. */
    fun setActive(context: Context, url: String): NativeServerProfile? = synchronized(this) {
        val norm = NativeServerProfile.normalizeServerUrl(url) ?: return null
        val p = get(context)
        val (existing, _) = loadStateLocked(p)
        val hit = existing.firstOrNull { it.url == norm } ?: return null
        writeStateLocked(p, existing, norm, signedOut = false)
        hit
    }

    /** Clears the saved password for the active (or specified) server and marks signed-out while keeping URL/headers. */
    fun clearPassword(context: Context, url: String? = null) = synchronized(this) {
        val p = get(context)
        val (existing, active) = loadStateLocked(p)
        val target = NativeServerProfile.normalizeServerUrl(url) ?: active
        val updated = existing.map { item ->
            if (item.url == target) item.copy(password = "") else item
        }
        writeStateLocked(p, updated, active, signedOut = true)
    }

    /** Encodes all profiles JSON for passing into `OpenCodeRuneActivity` / Rust (`OPENCODE_ANDROID_SERVERS_JSON`). */
    fun encodeAllForRust(context: Context, selectUrl: String? = null): String = synchronized(this) {
        val (existing, active) = loadStateLocked(get(context))
        NativeServerProfile.encodeProfilesJson(existing, selectUrl ?: active, includePasswords = true)
    }

    /** Removes all stored server configuration from this device. */
    fun clearAll(context: Context) = synchronized(this) {
        val ok = get(context).edit().clear().commit()
        check(ok) { "Cannot clear native server store" }
    }
}
